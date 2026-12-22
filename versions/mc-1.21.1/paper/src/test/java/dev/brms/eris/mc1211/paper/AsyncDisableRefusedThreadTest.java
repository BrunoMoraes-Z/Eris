// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Disabling a plugin at run time on a system that refuses another thread. */
class AsyncDisableRefusedThreadTest {

    @Test
    void theThreadsThereAreStartTheQueuedTasksBeforeTheLoaderCloses(@TempDir Path tmp)
            throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.occupyThePool();
        server.pool()
                .setThreadFactory(runnable -> {
                    throw new OutOfMemoryError("unable to create native thread (simulated)");
                });
        server.submitSaves();
        AtomicBoolean savedBeforeClose = new AtomicBoolean();
        AsyncStopFixture.onDisable(
                () -> savedBeforeClose.set(AsyncStopFixture.awaitSaves(AsyncStopFixture.SAVES)));
        new Thread(
                        () -> {
                            try {
                                Thread.sleep(500);
                            } catch (InterruptedException e) {
                                throw new AssertionError(e);
                            }
                            server.release.countDown();
                        })
                .start();

        Bukkit.getPluginManager().disablePlugin(server.plugin);

        assertThat(savedBeforeClose).isTrue();
        assertThat(server.log).noneMatch(line -> line.contains("did not run"));
        server.binding.close();
    }
}
