// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The binding's share of one wither event with an empty handler (ADR-045 section 4): the event, the
 * block and the lookups, without the platform's payload. It runs in the {@code allocationTest} task
 * with escape analysis off.
 */
class EntityWorldAllocationTest {

    private static final int EVENTS = 100_000;

    @Test
    void oneChangeEventStaysSmall(@TempDir Path tmp) throws IOException {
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
            Bukkit.getPluginManager()
                    .registerEvent(
                            EntityChangeBlockEvent.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, event) -> {},
                            Bukkit.getPluginManager().getPlugin("Hello"));
            var hook =
                    new EntityBlockChange(
                            EntityBlockChange.Kind.CHANGE,
                            new FakeWorlds.FakeLiving(
                                    bridge,
                                    "minecraft:wither",
                                    new LocationRecord("minecraft:overworld", 0, 70, 0, 0, 0)),
                            "minecraft:overworld",
                            new BlockCoord(1, 70, 1),
                            () -> "minecraft:air");
            com.sun.management.ThreadMXBean bean =
                    (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long best = Long.MAX_VALUE;
            for (int round = 0; round < 8; round++) {
                long before = bean.getCurrentThreadAllocatedBytes();
                for (int i = 0; i < EVENTS; i++) {
                    bridge.changeBlock.fire(hook);
                }
                best = Math.min(best, bean.getCurrentThreadAllocatedBytes() - before);
            }
            System.out.println("ERIS-ALLOC entity-world binding bytes/event=" + best / EVENTS);
            assertThat(best / EVENTS).isLessThanOrEqualTo(200L);
        }
    }
}
