// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;

/** The script and the checks the {@code eventsdrive} differentials of ADR-064 and ADR-065 share. */
final class EventScripts {

    private EventScripts() {}

    static FixtureScript.Builder drive(String name, String scenario) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.eventsDrivePlugin())
                .file("plugins/EventsDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "ev: enabled " + scenario)
                .joinAndWalk("ErisBot", Duration.ofMinutes(15), "wg: welcome", "wg: scenario done");
    }

    static FixtureScript script(FixtureScript.Builder script, List<String> labels) {
        for (String label : labels) {
            script.awaitConsole(label, "ev: " + label + ": .*");
        }
        return script.stop().build();
    }

    static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> text.startsWith("console: ev: "))
                .toList();
    }

    /** The staged rows are the same on both servers. */
    static void requireSame(Result result) {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(rows(result.eris())).noneMatch(row -> row.contains("step threw"));
    }

    /**
     * Both servers show each of these rows: equal rows alone would also pass if nothing ran. Each
     * entry is a regular expression for the part after {@code ev: }.
     */
    static void requireOnBoth(Result result, String... patterns) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String pattern : patterns) {
                assertThat(rows(side))
                        .as("%s on %s", pattern, side.target())
                        .anyMatch(row -> row.matches(".*ev: " + pattern + ".*"));
            }
        }
    }
}
