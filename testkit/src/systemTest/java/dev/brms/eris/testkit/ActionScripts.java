// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** The script and the checks the {@code actiondrive} differentials of ADR-043 share. */
final class ActionScripts {

    private ActionScripts() {}

    static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("player-action-" + scenario)
                .plugin(TestEnvironment.actionDrivePlugin())
                .file("plugins/ActionDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "action: enabled")
                .awaitConsole("staged", "action: staged")
                .joinAndWalk("ErisBot", Duration.ofMinutes(15), "wg: welcome", "wg: scenario done");
    }

    static FixtureScript script(FixtureScript.Builder script, List<String> labels) {
        for (String label : labels) {
            script.awaitConsole(label, "action: " + label + ": .*");
        }
        return script.stop().build();
    }

    static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    static void requireSame(Result result) throws IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(rows(result.eris())).noneMatch(row -> row.contains("TIMEOUT"));
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }

    /** Both servers show each of these texts: equal rows alone would also pass if nothing ran. */
    static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }
}
