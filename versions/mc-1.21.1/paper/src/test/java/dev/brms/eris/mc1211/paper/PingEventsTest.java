// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import dev.brms.eris.bridge.ServerPing;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the binding writes back from {@code PaperServerListPingEvent} (ADR-069 section 4). */
@SuppressWarnings({"deprecation", "removal"}) // what plugins still call
class PingEventsTest {

    private static final String MOTD = "\"\u00a7aGreen\"";

    private static ServerPing ping(int online, String host, int port) {
        return new ServerPing(
                null,
                host,
                port,
                767,
                new ServerPing.Answer(MOTD, online, 20, false, List.of(), "1.21.1", 767, null));
    }

    /** Off the main thread, as the platform's pool does. */
    private static ServerPing fire(FakeBridge bridge, ServerPing ping) throws Exception {
        CompletableFuture.runAsync(() -> bridge.serverPing.fire(ping)).get();
        return ping;
    }

    @Test
    void writesBackOnlyWhatAPluginChanged(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            bridge.online.add(new FakeBridge.FakePlayer("Vanished"));
            AtomicReference<Consumer<PaperServerListPingEvent>> act = new AtomicReference<>();
            Bukkit.getPluginManager()
                    .registerEvent(
                            PaperServerListPingEvent.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, event) -> act.get().accept((PaperServerListPingEvent) event),
                            Bukkit.getPluginManager().getPlugin("Hello"));

            // Nothing changed: no member is edited, the legacy codes of the MOTD included.
            act.set(event -> assertThat(event.getMotd()).isEqualTo("\u00a7aGreen"));
            assertThat(fire(bridge, ping(1, "host", 1)).edited()).isFalse();

            // The game's count is older than the player: removing him does not go below 0.
            int[] seen = {Integer.MIN_VALUE};
            act.set(event -> {
                Iterator<Player> players = event.iterator();
                while (players.hasNext()) {
                    players.next();
                    players.remove();
                }
                seen[0] = event.getNumPlayers();
            });
            ServerPing removed = fire(bridge, ping(0, "host", 1));
            assertThat(seen[0]).isZero();
            assertThat(removed.online()).isZero();
            assertThat(removed.edited()).isFalse();

            act.set(event -> event.setHidePlayers(true));
            ServerPing hidden = fire(bridge, ping(3, "host", 1));
            assertThat(hidden.hidePlayers()).isTrue();
            assertThat(hidden.edited(ServerPing.Member.ONLINE)).isFalse();
            assertThat(hidden.edited(ServerPing.Member.MAX)).isFalse();

            act.set(event -> event.setNumPlayers(-1));
            assertThat(fire(bridge, ping(3, "host", 1)).online()).isEqualTo(-1);

            // Paper's virtual host; no address is no error.
            String[] host = new String[1];
            act.set(event ->
                    host[0] =
                            event.getClient().getVirtualHost().getHostString()
                                    + " "
                                    + event.getHostname());
            fire(bridge, ping(1, "play.example.\0FML", 25565));
            assertThat(host[0]).isEqualTo("play.example ");
        }
    }
}
