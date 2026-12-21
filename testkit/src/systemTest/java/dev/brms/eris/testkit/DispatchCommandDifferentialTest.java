// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-034 track 3: {@code Bukkit.dispatchCommand} for {@code tp}, {@code give} and an unknown label
 * answers {@code true/true/false} on Paper build 133 and on Eris, and the commands take effect (the
 * bot moved to 100/100 and holds the diamonds). The shape lines pin Paper's label handling: case
 * and repeated spaces are folded, a leading slash and an empty line are unknown.
 */
class DispatchCommandDifferentialTest {

    static final FixtureScript DISPATCH =
            FixtureScript.named("dispatch-command")
                    .plugin(TestEnvironment.dispatchDrivePlugin())
                    .awaitConsole("enabled", "dispatch: enabled")
                    .joinAndStay("ErisBot", java.time.Duration.ofMinutes(2), "dispatch: done")
                    .awaitConsole("ran", "dispatch: ran=.*")
                    .awaitConsole("shape", "dispatch: shape .*")
                    .awaitConsole("effect", "dispatch: effect .*")
                    .stop()
                    .build();

    @Test
    void dispatchCommandRunsTheGamesCommandsAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(DISPATCH);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
        assertThat(result.markdown()).contains("dispatch: ran=true/true/false");
        assertThat(result.markdown()).contains("effect x=100 z=100 diamonds=");
    }
}
