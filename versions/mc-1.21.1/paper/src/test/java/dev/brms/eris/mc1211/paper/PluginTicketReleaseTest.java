// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ChunkCoord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The tickets of a plugin whose {@code onDisable} throws are released too (ADR-066 A). */
class PluginTicketReleaseTest {

    @Test
    @SuppressWarnings("try") // the binding is held open, not called
    void theTicketsAreReleasedWhenOnDisableThrowsOffTheServerThread(@TempDir Path tmp)
            throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(PaperBindingEndToEndTest.fixtureJar("failing"), plugins.resolve("failing.jar"));
        System.setProperty("eris.fixture.failing.ticket", "true");
        System.setProperty("eris.fixture.failing.enable.succeeds", "true");
        System.setProperty("eris.fixture.failing.disable", "true");
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            FakeWorlds.FakeWorld world = (FakeWorlds.FakeWorld) bridge.worlds().defaultWorld();
            assertThat(world.tickets)
                    .containsOnly(Map.entry(new ChunkCoord(5, 5), Set.of("Failing")));
            // Disabled from another thread: the release reaches the server thread by its queue.
            Thread worker =
                    new Thread(() ->
                            Bukkit.getPluginManager()
                                    .disablePlugin(Bukkit.getPluginManager().getPlugin("Failing")));
            worker.start();
            while (worker.isAlive()) {
                bridge.tick(1);
                worker.join(10);
            }
            bridge.tick(1);
            assertThat(world.tickets).isEmpty();
        } finally {
            System.clearProperty("eris.fixture.failing.ticket");
            System.clearProperty("eris.fixture.failing.enable.succeeds");
            System.clearProperty("eris.fixture.failing.disable");
        }
    }
}
