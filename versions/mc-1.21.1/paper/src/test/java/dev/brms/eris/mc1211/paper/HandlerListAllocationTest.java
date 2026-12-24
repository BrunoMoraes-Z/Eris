// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-042: the hot path of {@code HandlerList} dispatch allocates nothing, with no listener and
 * with one registered through the API. It runs in the {@code allocationTest} task, with escape
 * analysis off.
 */
class HandlerListAllocationTest {

    private static final int CALLS = 500_000;
    private static final int ROUNDS = 5;

    public static final class Idle extends Event {
        private static final HandlerList HANDLERS = new HandlerList();

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    @Test
    void dispatchAndTheIdleQueriesAllocateNothing(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        try (PaperBinding binding =
                new PaperBinding(
                        new FakeBridge(),
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            ErisPluginManager manager = ((ErisServer) Bukkit.getServer()).erisPluginManager();
            Idle event = new Idle();

            assertNothingAllocated(
                    "no listener",
                    () -> {
                        event.callEvent();
                        manager.hasListeners(Idle.class);
                        manager.hasCancelAwareListeners(Idle.class);
                    });

            int[] calls = {0};
            Bukkit.getPluginManager()
                    .registerEvent(
                            Idle.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, fired) -> calls[0]++,
                            Bukkit.getPluginManager().getPlugin("Hello"));
            assertNothingAllocated("one listener", event::callEvent);
            assertThat(calls[0]).isPositive();
        }
    }

    /** The smallest of several rounds: a one-off (a compilation, a counter cell) does not count. */
    private static void assertNothingAllocated(String what, Runnable operation) {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        double[] rounds = new double[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            long before = threads.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < CALLS; i++) {
                operation.run();
            }
            rounds[round] = (threads.getCurrentThreadAllocatedBytes() - before) / (double) CALLS;
        }
        assertThat(Arrays.stream(rounds).min().orElseThrow())
                .as("%s: bytes per call %s", what, Arrays.toString(rounds))
                .isLessThan(0.1);
    }
}
