// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockBreak;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-028 on the Paper side: a payload a mod already cancelled reaches the plugins that ask for
 * cancelled events, as cancelled, and nothing a plugin does changes the game's outcome.
 */
@SuppressWarnings("deprecation")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class VetoedEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final Listener listener = new Listener() {};
    private final List<String> log = new ArrayList<>();
    private final java.util.Map<String, Boolean> behaviour = new java.util.HashMap<>();
    private final java.util.Set<String> registered = new java.util.HashSet<>();
    private PaperBinding binding;
    private Plugin plugin;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @AfterEach
    void reset() {
        log.clear();
        behaviour.clear();
    }

    /**
     * Registers a listener once (a plugin's handlers can only be removed by disabling it) and arms
     * it for the running test: it logs the flag it reads, then sets {@code to}.
     */
    private void listen(String name, EventPriority priority, boolean ignoreCancelled, boolean to) {
        behaviour.put(name, to);
        if (!registered.add(name)) {
            return;
        }
        Bukkit.getPluginManager()
                .registerEvent(
                        BlockBreakEvent.class,
                        listener,
                        priority,
                        (l, event) -> {
                            Boolean set = behaviour.get(name);
                            if (set == null) {
                                return;
                            }
                            BlockBreakEvent e = (BlockBreakEvent) event;
                            log.add(name + ":" + e.isCancelled());
                            e.setCancelled(set);
                            log.add(name + "-after:" + e.isCancelled());
                        },
                        plugin,
                        ignoreCancelled);
    }

    private BlockBreak payload(boolean vetoed) {
        FakeBridge.FakePlayer player = bridge.connect("Breaker");
        return new BlockBreak(
                player, "minecraft:overworld", 4, 62, 4, "minecraft:stone", 3, vetoed);
    }

    @Test
    void aVetoedEventReadsCancelledAndAnUncancelDoesNotStick() {
        listen("first", EventPriority.LOW, false, false);
        listen("second", EventPriority.NORMAL, false, false);
        BlockBreak hook = payload(true);

        bridge.blocks.breakHook.fireVetoed(hook);

        assertThat(log)
                .containsExactly(
                        "first:true", "first-after:false", "second:true", "second-after:false");
        assertThat(hook.vetoed()).isTrue();
        assertThat(hook.exp()).as("nothing is written back").isEqualTo(3);
    }

    @Test
    void anIgnoreCancelledListenerDoesNotRunForAVetoedEvent() {
        listen("aware", EventPriority.NORMAL, false, true);
        listen("ignoring", EventPriority.HIGH, true, true);

        bridge.blocks.breakHook.fireVetoed(payload(true));

        assertThat(log).containsExactly("aware:true", "aware-after:true");
    }

    @Test
    void aNonVetoedEventBehavesAsBefore() {
        listen("first", EventPriority.LOW, true, true);
        listen("second", EventPriority.NORMAL, false, false);
        BlockBreak hook = payload(false);

        bridge.blocks.breakHook.fire(hook);

        assertThat(log)
                .containsExactly(
                        "first:false", "first-after:true", "second:true", "second-after:false");
        assertThat(hook.cancelled()).as("the last plugin's value wins, as in Paper").isFalse();
        assertThat(hook.vetoed()).isFalse();
    }

    @Test
    @Order(1)
    void wantsCancelledFlipsWhenTheFirstCancelAwareListenerRegisters() {
        assertThat(bridge.blocks.breakHook.wantsCancelled()).isFalse();
        listen("ignoringOnly", EventPriority.NORMAL, true, false);
        assertThat(bridge.blocks.breakHook.wantsCancelled()).isFalse();

        listen("awareFlip", EventPriority.NORMAL, false, false);
        assertThat(bridge.blocks.breakHook.wantsCancelled()).isTrue();
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void wantsCancelledFlipsBackWhenThePluginIsDisabled() {
        assertThat(bridge.blocks.breakHook.wantsCancelled()).isTrue();

        Bukkit.getPluginManager().disablePlugin(plugin);

        assertThat(bridge.blocks.breakHook.wantsCancelled()).isFalse();
    }

    @Test
    void aThrowingListenerNeitherBreaksTheChainNorLiftsTheVeto() {
        Bukkit.getPluginManager()
                .registerEvent(
                        BlockBreakEvent.class,
                        listener,
                        EventPriority.LOW,
                        (l, event) -> {
                            if (behaviour.containsKey("thrower")) {
                                ((BlockBreakEvent) event).setCancelled(false);
                                throw new IllegalStateException("boom");
                            }
                        },
                        plugin);
        behaviour.put("thrower", false);
        listen("after", EventPriority.NORMAL, false, false);

        bridge.blocks.breakHook.fireVetoed(payload(true));

        assertThat(log).startsWith("after:true");
    }

    @SuppressWarnings("unused")
    private static void unused(Event e) {}
}
