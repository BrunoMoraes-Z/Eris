// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Disabling a plugin while the server runs, with tasks of it that have no thread yet. */
class AsyncDisableTest {

    @Test
    void queuedTasksStartBeforeTheClassLoaderCloses(@TempDir Path tmp) throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.occupyThePool();
        server.submitSaves();
        AtomicBoolean savedBeforeClose = new AtomicBoolean();
        AsyncStopFixture.onDisable(
                () -> savedBeforeClose.set(AsyncStopFixture.awaitSaves(AsyncStopFixture.SAVES)));

        Bukkit.getPluginManager().disablePlugin(server.plugin);
        server.release.countDown();

        assertThat(savedBeforeClose).isTrue();
        assertThat(server.log).noneMatch(line -> line.contains("NoClassDefFoundError"));
        assertThat(server.log).noneMatch(line -> line.contains("did not run"));
        server.binding.close();
    }
}
