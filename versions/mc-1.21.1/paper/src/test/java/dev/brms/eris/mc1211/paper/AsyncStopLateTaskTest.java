// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A task that outlives the wait of a dedicated server's stop keeps the database drivers and the
 * library resolver: it may still be saving.
 */
class AsyncStopLateTaskTest {

    @Test
    void theDriversStayForATaskThatOutlivesTheWait(@TempDir Path tmp) throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.binding.processEndsAfterClose();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        server.async(() -> {
            AsyncStopFixture.await(server.release);
            try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
                outcome.set("saved " + connection.isValid(1));
            } catch (Exception e) {
                outcome.set(e.toString());
            }
            done.countDown();
        });
        long drivers = AsyncStopFixture.registeredDrivers();
        assertThat(drivers).isPositive();

        server.binding.close();

        assertThat(server.binding.layerStillInUse()).isTrue();
        assertThat(AsyncStopFixture.registeredDrivers()).isEqualTo(drivers);
        var library = dev.brms.eris.mc1211.paper.library.LibrarySupport.class;
        var config = library.getDeclaredField("config");
        config.setAccessible(true);
        assertThat(config.get(null)).isNotNull();
        server.release.countDown();
        assertThat(AsyncStopFixture.await(done)).isTrue();
        assertThat(outcome.get()).isEqualTo("saved true");
    }
}
