// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PluginChannelChange;
import dev.brms.eris.bridge.PluginMessageIn;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-037 U1: the binding of plugin messaging. The Bukkit channel name {@code BungeeCord} and the
 * wire id {@code bungeecord:main} map both ways, the platform is told every change of the incoming
 * channels, a message reaches the listener under the name it registered, registration changes fire
 * Paper's events, and a send goes to the bridge only for a channel the client registered.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PluginMessagingTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeBridge.FakePlayer player;
    private Plugin hello;
    private final List<String> events = new ArrayList<>();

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
        hello = Bukkit.getPluginManager().getPlugin("Hello");
        player = new FakeBridge.FakePlayer("Alice");
        player.game = bridge;
        bridge.online.add(player);
        Listener marker = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerRegisterChannelEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (l, e) -> events.add("+" + ((PlayerRegisterChannelEvent) e).getChannel()),
                        hello);
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerUnregisterChannelEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (l, e) -> events.add("-" + ((PlayerUnregisterChannelEvent) e).getChannel()),
                        hello);
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @Test
    void theChannelNamesMapBothWays() {
        assertThat(PluginMessaging.toWire("BungeeCord")).isEqualTo("bungeecord:main");
        assertThat(PluginMessaging.toWire("velocity:player_info"))
                .isEqualTo("velocity:player_info");
        assertThat(PluginMessaging.toBukkit("bungeecord:main")).isEqualTo("BungeeCord");
        assertThat(PluginMessaging.toBukkit("velocity:player_info"))
                .isEqualTo("velocity:player_info");
        assertThat(PluginMessaging.toBukkit("Not A Channel")).isNull();
    }

    @Test
    void thePlatformIsToldEveryChangeOfTheIncomingChannels() {
        PluginMessageListener listener = (channel, p, data) -> {};
        var messenger = Bukkit.getMessenger();
        messenger.registerIncomingPluginChannel(hello, "BungeeCord", listener);
        assertThat(bridge.pluginMessaging.incoming).containsExactly("bungeecord:main");
        messenger.registerIncomingPluginChannel(hello, "eris_test:one", listener);
        assertThat(bridge.pluginMessaging.incoming)
                .containsExactlyInAnyOrder("bungeecord:main", "eris_test:one");
        messenger.unregisterIncomingPluginChannel(hello, "eris_test:one");
        assertThat(bridge.pluginMessaging.incoming).containsExactly("bungeecord:main");
        messenger.unregisterIncomingPluginChannel(hello);
        assertThat(bridge.pluginMessaging.incoming).isEmpty();
    }

    @Test
    void aMessageReachesTheListenerUnderTheNameItRegistered() {
        List<String> seen = new ArrayList<>();
        PluginMessageListener listener =
                (channel, p, data) -> seen.add(channel + ":" + p.getName() + ":" + data.length);
        Bukkit.getMessenger().registerIncomingPluginChannel(hello, "BungeeCord", listener);
        try {
            bridge.pluginMessaging.inbound.fire(
                    new PluginMessageIn(player, "bungeecord:main", new byte[] {1, 2, 3}));
            assertThat(seen).containsExactly("BungeeCord:Alice:3");
        } finally {
            Bukkit.getMessenger().unregisterIncomingPluginChannel(hello);
        }
    }

    @Test
    void aListenerThatThrowsDoesNotReachThePlatform() {
        PluginMessageListener listener =
                (channel, p, data) -> {
                    throw new IllegalStateException("expected by the test");
                };
        Bukkit.getMessenger().registerIncomingPluginChannel(hello, "eris_test:boom", listener);
        try {
            bridge.pluginMessaging.inbound.fire(
                    new PluginMessageIn(player, "eris_test:boom", new byte[0]));
        } finally {
            Bukkit.getMessenger().unregisterIncomingPluginChannel(hello);
        }
    }

    @Test
    void registrationChangesFireThePaperEventsUnderTheBukkitName() {
        events.clear();
        assertThat(bridge.pluginMessaging.change.hasSubscribers()).as("subscribed").isTrue();
        bridge.pluginMessaging.change.fire(
                new PluginChannelChange(player, "bungeecord:main", true));
        bridge.pluginMessaging.change.fire(
                new PluginChannelChange(player, "bungeecord:main", false));
        assertThat(events).containsExactly("+BungeeCord", "-BungeeCord");
    }

    @Test
    void aSendReachesTheBridgeOnlyForAChannelTheClientRegistered() {
        var messenger = Bukkit.getMessenger();
        messenger.registerOutgoingPluginChannel(hello, "BungeeCord");
        try {
            Player alice = Bukkit.getPlayer("Alice");
            alice.sendPluginMessage(hello, "BungeeCord", new byte[] {1, 2});
            assertThat(player.pluginMessages).isEmpty();

            player.pluginChannels.add("bungeecord:main");
            alice.sendPluginMessage(hello, "BungeeCord", new byte[] {1, 2});
            assertThat(player.pluginMessages).containsExactly("bungeecord:main:2");
            assertThat(alice.getListeningPluginChannels()).containsExactly("BungeeCord");
            assertThat(Bukkit.getServer().getListeningPluginChannels())
                    .isEqualTo(Set.of("BungeeCord"));
        } finally {
            player.pluginChannels.clear();
            messenger.unregisterOutgoingPluginChannel(hello);
        }
    }

    @Test
    void aChannelAModOwnsIsWarnedOnceAndLeftOut() {
        List<String> warnings = new ArrayList<>();
        java.util.logging.Handler handler =
                new java.util.logging.Handler() {
                    @Override
                    public void publish(java.util.logging.LogRecord record) {
                        if (record.getLevel() == java.util.logging.Level.WARNING) {
                            warnings.add(
                                    java.text.MessageFormat.format(
                                            record.getMessage(), record.getParameters()));
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        java.util.logging.Logger log = java.util.logging.Logger.getLogger("Minecraft");
        log.addHandler(handler);
        bridge.pluginMessaging.reserved.add("create:packet");
        PluginMessageListener listener = (channel, p, data) -> {};
        var messenger = Bukkit.getMessenger();
        try {
            messenger.registerIncomingPluginChannel(hello, "create:packet", listener);
            messenger.registerOutgoingPluginChannel(hello, "create:packet");
            messenger.registerOutgoingPluginChannel(hello, "create:packet");
            messenger.registerIncomingPluginChannel(hello, "eris_test:free", listener);
            assertThat(bridge.pluginMessaging.incoming).containsExactly("eris_test:free");
            assertThat(warnings).hasSize(2);
            assertThat(warnings.get(0))
                    .contains("Hello")
                    .contains("incoming")
                    .contains("create:packet");
            assertThat(warnings.get(1)).contains("outgoing");

            player.pluginChannels.add("create:packet");
            int before = player.pluginMessages.size();
            Bukkit.getPlayer("Alice").sendPluginMessage(hello, "create:packet", new byte[1]);
            assertThat(player.pluginMessages).hasSize(before);
        } finally {
            log.removeHandler(handler);
            bridge.pluginMessaging.reserved.clear();
            player.pluginChannels.clear();
            messenger.unregisterIncomingPluginChannel(hello);
            messenger.unregisterOutgoingPluginChannel(hello);
        }
    }

    /** ADR-037 B.6: two threads registering at once must not let the older set be pushed last. */
    @Test
    void concurrentRegistrationsNeverLoseAChannel() throws Exception {
        PluginMessageListener listener = (channel, from, message) -> {};
        java.util.Set<String> before = bridge.pluginMessaging.incoming;
        java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.ExecutorService threads =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        int lost = 0;
        try {
            for (int round = 0; round < 20_000; round++) {
                List<java.util.concurrent.Future<?>> both = new ArrayList<>();
                for (int k = 0; k < 2; k++) {
                    String channel = "race:c" + k;
                    both.add(
                            threads.submit(() -> {
                                barrier.await();
                                Bukkit.getMessenger()
                                        .registerIncomingPluginChannel(hello, channel, listener);
                                return null;
                            }));
                }
                for (java.util.concurrent.Future<?> done : both) {
                    done.get();
                }
                if (!bridge.pluginMessaging.incoming.containsAll(Set.of("race:c0", "race:c1"))) {
                    lost++;
                }
                Bukkit.getMessenger().unregisterIncomingPluginChannel(hello, "race:c0");
                Bukkit.getMessenger().unregisterIncomingPluginChannel(hello, "race:c1");
                bridge.pluginMessaging.updates.clear();
            }
        } finally {
            threads.shutdownNow();
        }
        assertThat(lost).as("registrations lost of 20000").isZero();
        assertThat(bridge.pluginMessaging.incoming).isEqualTo(before);
    }
}
