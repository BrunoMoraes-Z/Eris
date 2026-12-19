// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerQuit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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

            FakeBridge.FakePlayer player = bridge.connect("Probe");
            bridge.chat.fire(new PlayerChat(player, "hi"));
            bridge.quit.fire(new PlayerQuit(player));

            assertThat(seen).containsExactlyInAnyOrderElementsOf(FiredEvents.types());
        }
    }
}
