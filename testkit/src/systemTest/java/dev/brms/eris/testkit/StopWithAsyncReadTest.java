// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import org.junit.jupiter.api.Test;

/**
 * ADR-022 Amendment F: a plugin whose {@code onDisable} joins an async task that is reading a chunk
 * which is not loaded. The server thread will run no load any more, so the task has to be released,
 * or the server never stops. Eris only: the wait has no time limit on either server.
 */
class StopWithAsyncReadTest {

    @Test
    void aReaderJoinedByOnDisableIsReleasedAndTheServerStops() throws Exception {
        Observed eris =
                DifferentialRun.run(
                        FixtureScript.named("async-tail-read")
                                .plugin(TestEnvironment.asyncTailPlugin())
                                .console("asynctail read", "asynctail: armed")
                                .stop()
                                .awaitFile("plugins/AsyncTail/read-end.txt", "read=.*")
                                .build(),
                        DifferentialRun.Target.ERIS);

        assertThat(eris.observations())
                .extracting(DifferentialRun.Observation::text)
                .contains(
                        "file plugins/AsyncTail/read-end.txt: read=Asynchronous block read aborted:"
                                + " the server is stopping;");
        assertThat(eris.exitCode()).isZero();
    }
}
