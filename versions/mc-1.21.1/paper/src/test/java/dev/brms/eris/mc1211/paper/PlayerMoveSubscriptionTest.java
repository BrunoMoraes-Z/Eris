// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-022 and ADR-030: the per-packet move hook is subscribed only while a plugin listens to {@code
 * PlayerMoveEvent}, so the platform gate stays off otherwise.
 */
class PlayerMoveSubscriptionTest {

    @Test
    void theHookFollowsTheListeners(@TempDir Path tmp) throws Exception {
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
            var plugin = Bukkit.getPluginManager().getPlugin("Hello");
            Listener listener = new Listener() {};

            assertThat(bridge.move.hasSubscribers()).as("no listener").isFalse();

            Bukkit.getPluginManager()
                    .registerEvent(
                            PlayerTeleportEvent.class,
                            listener,
                            EventPriority.NORMAL,
                            (l, e) -> {},
                            plugin);
            assertThat(bridge.move.hasSubscribers())
                    .as("a teleport listener does not subscribe the per-packet hook")
                    .isFalse();

            Bukkit.getPluginManager()
                    .registerEvent(
                            PlayerMoveEvent.class,
                            listener,
                            EventPriority.NORMAL,
                            (l, e) -> {},
                            plugin);
            assertThat(bridge.move.hasSubscribers()).as("a move listener").isTrue();

            Bukkit.getPluginManager().disablePlugin(plugin);
            assertThat(bridge.move.hasSubscribers()).as("the last listener is gone").isFalse();
        }
    }
}
