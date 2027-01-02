// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-057 track 5 step 4 (ADR-071 W2) on the pinned Paper reference and on Eris: the {@code
 * horsedrive} fixture calls the members of {@code AbstractHorse} and of its inventory on the
 * vanilla horses. Every line must be the same.
 */
class HorseDifferentialTest {

    private static final String[] ROWS = {
        "HORSE",
        "DONKEY",
        "MULE",
        "SKELETON_HORSE",
        "ZOMBIE_HORSE",
        "LLAMA",
        "TRADER_LLAMA",
        "CAMEL",
    };

    @Test
    void theHorseMembersAnswerAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("horse-members")
                        .plugin(TestEnvironment.horseDrivePlugin())
                        .awaitConsole("enabled", "horses: enabled")
                        .console("horsedrive", "horses: done yes");
        for (String row : ROWS) {
            script.awaitConsole(row, "horses: " + row + ": .*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Equal lines alone would also pass if both failed: what each side must have shown.
        String lines = result.markdown();
        for (String row : ROWS) {
            assertThat(lines)
                    .contains("horses: " + row + ": shape horse=true")
                    .containsPattern("horses: " + row + ": .*saddle=SADDLE SADDLE;");
        }
    }
}
