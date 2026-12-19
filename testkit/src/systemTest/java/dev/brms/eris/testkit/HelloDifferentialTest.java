// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * G10 (docs/PLUGIN-ROADMAP.md): the hello fixture plugin runs the same script on the pinned Paper
 * reference and on Eris, and what a player or an operator sees must be identical. A difference is a
 * finding about Eris (or about the fixture), never something to normalise away here.
 */
class HelloDifferentialTest {

    static final FixtureScript HELLO =
            FixtureScript.named("hello")
                    .plugin(TestEnvironment.helloPlugin())
                    .awaitConsole("enabled", "hello: enabled")
                    .awaitConsole("scheduled task", "hello: scheduled task ran")
                    .console("hello", "Hello, \\S+!")
                    .join("ErisBot", "Welcome, ErisBot!")
                    .stop()
                    .awaitConsole("disabled", "hello: disabled")
                    .build();

    @Test
    void helloPluginBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(HELLO);
        System.out.println(result.markdown());

        // The harness itself works: the reference really observed every step.
        assertThat(result.reference().observations())
                .as("Paper reference observations")
                .noneMatch(line -> line.startsWith("NOT OBSERVED"));
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
        assertThat(result.differences()).as("Paper vs Eris").isEmpty();
    }
}
