// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDamage;
import dev.brms.eris.bridge.BlockDestroy;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockSide;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The destroy and mining events of ADR-067 over a fake bridge: what travels back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MiningEventsTest {

    private static final BlockRef AT =
            new BlockRef("minecraft:overworld", new BlockCoord(3, 63, 4));

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
    private int generation;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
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

    /** One binding per JVM, and listeners cannot be removed: older tests' handlers go quiet. */
    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void on(Class<E> type, Consumer<E> handler) {
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private static BlockDestroy destroy(AtomicInteger rolls) {
        return new BlockDestroy(
                AT,
                "minecraft:stone",
                "minecraft:air",
                true,
                () -> {
                    rolls.incrementAndGet();
                    return 3;
                });
    }

    @Test
    void anUntouchedDestroyRollsNoExperienceAndEditsNothing() {
        on(BlockDestroyEvent.class, e -> {});
        AtomicInteger rolls = new AtomicInteger();
        BlockDestroy hook = destroy(rolls);

        bridge.blocks.destroyHook.fire(hook);

        assertThat(rolls).hasValue(0);
        assertThat(hook.expEdited()).isFalse();
        assertThat(hook.effectState()).isEqualTo("minecraft:stone");
        assertThat(hook.playEffect()).isTrue();
        assertThat(hook.dropItems()).isTrue();
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void readingTheExperienceIsNotAnEdit() {
        on(
                BlockDestroyEvent.class,
                e -> {
                    assertThat(e.getExpToDrop()).isEqualTo(3);
                    assertThat(e.getEventName()).isEqualTo("BlockDestroyEvent");
                    assertThat(e.getNewState().getMaterial()).isEqualTo(Material.AIR);
                });
        AtomicInteger rolls = new AtomicInteger();
        BlockDestroy hook = destroy(rolls);

        bridge.blocks.destroyHook.fire(hook);

        assertThat(rolls).hasValue(1);
        assertThat(hook.expEdited()).isFalse();
    }

    @Test
    void whatAPluginSetsTravelsBack() {
        on(
                BlockDestroyEvent.class,
                e -> {
                    e.setEffectBlock(Bukkit.createBlockData(Material.DIRT));
                    e.setPlayEffect(false);
                    e.setWillDrop(false);
                    e.setExpToDrop(9);
                    assertThat(e.getExpToDrop()).isEqualTo(9);
                });
        BlockDestroy hook = destroy(new AtomicInteger());

        bridge.blocks.destroyHook.fire(hook);

        assertThat(hook.effectState()).isEqualTo("minecraft:dirt");
        assertThat(hook.playEffect()).isFalse();
        assertThat(hook.dropItems()).isFalse();
        assertThat(hook.expEdited()).isTrue();
        assertThat(hook.exp()).isEqualTo(9);
    }

    @Test
    void damageCarriesPapersArgumentsAndTheAnswers() {
        on(
                BlockDamageEvent.class,
                e -> {
                    assertThat(e.getBlockFace()).isEqualTo(BlockFace.WEST);
                    assertThat(e.getItemInHand().getType()).isEqualTo(Material.DIAMOND);
                    assertThat(e.getInstaBreak()).isFalse();
                    e.setInstaBreak(true);
                    e.setCancelled(true);
                });
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Miner");
        player.game = bridge;
        bridge.online.add(player);
        var diamond = new FakeStack(dev.brms.eris.bridge.ItemSnapshot.of("minecraft:diamond", 1));
        BlockDamage hook =
                new BlockDamage(
                        player,
                        AT,
                        "minecraft:stone",
                        BlockSide.WEST,
                        new FakeLiveStack(bridge, null, 0, diamond),
                        false);

        bridge.blocks.miningHook.fire(hook);

        assertThat(hook.instaBreak()).isTrue();
        assertThat(hook.cancelled()).isTrue();
    }
}
