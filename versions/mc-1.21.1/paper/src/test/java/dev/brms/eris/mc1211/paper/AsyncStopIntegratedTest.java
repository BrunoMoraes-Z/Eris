// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A server whose process goes on releases everything, even with a task still running. */
class AsyncStopIntegratedTest {

    @Test
    void theDriversAreRemovedWhenTheProcessGoesOn(@TempDir Path tmp) throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        server.async(() -> AsyncStopFixture.await(server.release));
        assertThat(AsyncStopFixture.registeredDrivers()).isPositive();

        server.binding.close();

        assertThat(server.binding.layerStillInUse()).isFalse();
        assertThat(AsyncStopFixture.registeredDrivers()).isZero();
        server.release.countDown();
    }
}
