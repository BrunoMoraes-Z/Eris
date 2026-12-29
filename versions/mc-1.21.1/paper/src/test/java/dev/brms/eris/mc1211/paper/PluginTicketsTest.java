// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The chunk tickets of plugins (ADR-066 Amendment A) over a fake bridge. */
@SuppressWarnings("try") // the binding is held open, not called
class PluginTicketsTest {

    private static PaperBinding start(FakeBridge bridge, Path tmp, String... fixtures)
            throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : fixtures) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        PluginTicketsTest.class.getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        return binding;
    }

    private static FakeWorlds.FakeWorld fake(FakeBridge bridge) {
        return (FakeWorlds.FakeWorld) bridge.worlds().defaultWorld();
    }

    @Test
    void ticketsAreTakenListedRefusedAndReleasedWithThePlugin(@TempDir Path tmp) throws Exception {
        System.setProperty("eris.fixture.failing.ticket", "true");
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding = start(bridge, tmp, "failing", "hello")) {
            World world = Bukkit.getWorlds().get(0);
            Plugin hello = Bukkit.getPluginManager().getPlugin("Hello");
            // The ticket taken in the onEnable that threw is gone, and no other is given: the
            // plugin still says it is enabled.
            assertThat(fake(bridge).tickets).isEmpty();
            Plugin failing = Bukkit.getPluginManager().getPlugin("Failing");
            assertThatThrownBy(() -> world.addPluginChunkTicket(5, 5, failing))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("plugin is not enabled");
            listAndRemove(bridge, world, hello);
            queuedAddAfterTheDisable(bridge, world, hello);
        } finally {
            System.clearProperty("eris.fixture.failing.ticket");
        }
    }

    private static void listAndRemove(FakeBridge bridge, World world, Plugin hello) {
        assertThat(world.addPluginChunkTicket(5, 5, hello)).isTrue();
        assertThat(world.addPluginChunkTicket(5, 5, hello)).isFalse();
        assertThat(world.getPluginChunkTickets(5, 5)).containsExactly(hello);
        assertThat(world.getPluginChunkTickets(6, 5)).isEmpty();
        assertThat(world.getPluginChunkTickets()).containsOnlyKeys(hello);
        assertThat(world.getPluginChunkTickets().get(hello)).hasSize(1);
        assertThat(world.removePluginChunkTicket(5, 5, hello)).isTrue();
        assertThat(world.removePluginChunkTicket(5, 5, hello)).isFalse();
        assertThatThrownBy(() -> world.addPluginChunkTicket(5, 5, null))
                .isInstanceOf(IllegalArgumentException.class);

        world.addPluginChunkTicket(5, 5, hello);
        world.addPluginChunkTicket(7, 5, hello);
        world.removePluginChunkTickets(hello);
        assertThat(fake(bridge).tickets).isEmpty();

        // A ticket of an owner nobody knows is left out of what a plugin sees.
        fake(bridge).addPluginTicket(5, 5, "Gone");
        assertThat(world.getPluginChunkTickets(5, 5)).isEmpty();
        assertThat(world.getPluginChunkTickets()).isEmpty();
        fake(bridge).removePluginTickets("Gone");
    }

    /** The call passes its check off the server thread and reaches the server thread too late. */
    private static void queuedAddAfterTheDisable(FakeBridge bridge, World world, Plugin hello)
            throws InterruptedException {
        world.addPluginChunkTicket(7, 7, hello);
        AtomicReference<Object> answer = new AtomicReference<>();
        Thread worker = new Thread(() -> answer.set(world.addPluginChunkTicket(5, 5, hello)));
        worker.start();
        // Waiting for the server thread: it has passed its own check.
        while (worker.getState() != Thread.State.TIMED_WAITING) {
            Thread.onSpinWait();
        }
        Bukkit.getPluginManager().disablePlugin(hello);
        assertThat(fake(bridge).tickets).isEmpty();
        while (worker.isAlive()) {
            bridge.tick(1);
            worker.join(10);
        }
        assertThat(answer.get()).isEqualTo(false);
        assertThat(fake(bridge).tickets).isEmpty();
        assertThatThrownBy(() -> world.addPluginChunkTicket(5, 5, hello))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("plugin is not enabled");
    }
}
