// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tasks that save and then schedule a sync task, still queued when the server stops and their
 * plugin is disabled: the refused scheduling must not stop the other saves.
 */
class AsyncStopNotifyTest {

    private static final int TASKS = 40;

    @Test
    void everyTaskSavesThoughSchedulingFromADisabledPluginFails(@TempDir Path tmp)
            throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.occupyThePool();
        server.pool()
                .setThreadFactory(runnable -> {
                    throw new OutOfMemoryError("unable to create native thread (simulated)");
                });
        AtomicInteger saved = new AtomicInteger();
        for (int i = 0; i < TASKS; i++) {
            server.async(() -> {
                saved.incrementAndGet();
                Bukkit.getScheduler().runTask(server.plugin, () -> {});
            });
        }
        AsyncStopFixture.onDisable(() ->
                new Thread(
                                () -> {
                                    try {
                                        Thread.sleep(500);
                                    } catch (InterruptedException e) {
                                        throw new AssertionError(e);
                                    }
                                    server.release.countDown();
                                })
                        .start());

        server.binding.close();

        assertThat(saved.get()).isEqualTo(TASKS);
        assertThat(server.log).noneMatch(line -> line.contains("will be disabled"));
        assertThat(server.log).noneMatch(line -> line.contains("did not run"));
    }
}
