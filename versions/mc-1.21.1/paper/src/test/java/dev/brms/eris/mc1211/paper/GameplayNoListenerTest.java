// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.PistonMove;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** With no plugin listening to an event, its hook handler builds no Bukkit event. */
class GameplayNoListenerTest {

    @Test
    void anUnlistenedEventAllocatesNothing(@TempDir Path tmp) throws Exception {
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
            GameplayEvents events =
                    new GameplayEvents(
                            (ErisServer) Bukkit.getServer(),
                            ((ErisServer) Bukkit.getServer()).erisPluginManager());
            PistonMove move =
                    new PistonMove(
                            "minecraft:overworld",
                            new BlockCoord(0, 63, 0),
                            BlockSide.UP,
                            true,
                            List.of());
            for (int i = 0; i < 50_000; i++) {
                events.onPiston(move);
            }
            com.sun.management.ThreadMXBean mx =
                    (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long id = Thread.currentThread().threadId();
            long before = mx.getThreadAllocatedBytes(id);
            for (int i = 0; i < 100_000; i++) {
                events.onPiston(move);
            }

            assertThat(mx.getThreadAllocatedBytes(id) - before)
                    .as("bytes allocated by 100000 unlistened calls")
                    .isLessThan(20_000);
            assertThat(bridge.blocks.pistonHook.hasSubscribers())
                    .as("nobody listens, so the hook is not even subscribed")
                    .isFalse();
        }
    }
}
