// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.concurrent.ThreadFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A server stop on a system that refuses another thread: every plugin is still disabled, and the
 * tasks left queued at that point run afterwards with their plugin's classes still loadable.
 */
class AsyncStopRefusedThreadTest {

    @Test
    void theStopDisablesThePluginAndItsQueuedTasksStillRun(@TempDir Path tmp) throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.occupyThePool();
        ThreadFactory real = server.pool().getThreadFactory();
        server.pool()
                .setThreadFactory(runnable -> {
                    throw new OutOfMemoryError("unable to create native thread (simulated)");
                });
        server.submitSaves();
        // The tasks holding the threads end only after onDisable, when the loader would be closed.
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
        assertThat(real).isNotNull();

        server.binding.close();

        assertThat(AsyncStopFixture.disabled()).isEqualTo(1);
        assertThat(AsyncStopFixture.saved()).isEqualTo(AsyncStopFixture.SAVES);
        assertThat(server.log)
                .filteredOn(line -> line.contains("Could not start another async thread"))
                .hasSize(1);
        assertThat(server.log).noneMatch(line -> line.contains("NoClassDefFoundError"));
        assertThat(server.log).noneMatch(line -> line.contains("did not run"));
    }
}
