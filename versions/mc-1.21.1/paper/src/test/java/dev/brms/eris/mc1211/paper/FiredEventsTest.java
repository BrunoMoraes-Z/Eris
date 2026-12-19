// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.KickCause;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.ProfileData;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The "fired" flag of the coverage report is derived from {@link FiredEvents}: prove it is true.
 */
class FiredEventsTest {

    @Test
    void everyListedEventIsReallyDispatched(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : java.util.List.of("hello", "perms")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            var plugin = Bukkit.getPluginManager().getPlugin("Hello");
            Set<Class<?>> seen = ConcurrentHashMap.newKeySet();
            Listener marker = new Listener() {};
            for (var type : FiredEvents.types()) {
                Bukkit.getPluginManager()
                        .registerEvent(
                                type,
                                marker,
                                EventPriority.MONITOR,
                                (listener, event) -> seen.add(type),
                                plugin);
            }

            FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
            // The pre-login hook fires off the main thread, the others on it.
            java.util.concurrent.CompletableFuture.runAsync(() ->
                            bridge.preLogin.fire(
                                    new PlayerPreLogin(
                                            "Probe",
                                            player.uuid(),
                                            InetAddress.getLoopbackAddress(),
                                            false,
                                            "",
                                            new ProfileData(
                                                    player.uuid(), "Probe", java.util.List.of()))))
                    .get();
            bridge.login.fire(
                    new PlayerLogin(
                            player, InetAddress.getLoopbackAddress(), "", LoginResult.ALLOWED, ""));
            bridge.online.add(player);
            bridge.join.fire(new dev.brms.eris.bridge.PlayerJoin(player));
            bridge.kick.fire(
                    new PlayerKick(
                            player, KickCause.PLUGIN, "{\"text\":\"bye\"}", "{\"text\":\"gone\"}"));
            bridge.chat.fire(new PlayerChat(player, "hi"));
            bridge.quit.fire(new PlayerQuit(player));
            bridge.tick(1);
            Bukkit.getServicesManager().register(String.class, "x", plugin, ServicePriority.Normal);
            Bukkit.getServicesManager().unregister(String.class, "x");
            // Enabling happened before any test listener could exist: the Perms fixture, which
            // loads first, saw Hello being enabled and says so on the console.
            if (bridge.console.messages.contains("perms: PluginEnableEvent Hello")) {
                seen.add(PluginEnableEvent.class);
            }
            Bukkit.getPluginManager().disablePlugin(plugin);

            assertThat(seen).containsExactlyInAnyOrderElementsOf(FiredEvents.types());
        }
    }
}
