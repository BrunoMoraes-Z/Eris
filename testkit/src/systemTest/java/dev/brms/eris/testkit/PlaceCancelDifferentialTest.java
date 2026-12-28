// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.time.Duration;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * A refused placement on the pinned Paper reference and on Eris: the hand, the blocks and the
 * ground must be the same, except where Paper leaves the drops of a block it put back (ADR-022
 * Amendment J).
 */
class PlaceCancelDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "roots/refused",
                    "roots/accepted",
                    "last-use/refused",
                    "last-use/accepted",
                    "flint/refused",
                    "flint/accepted",
                    "bed/refused",
                    "chest/refused",
                    "chest/then-accepted");

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("place-cancel")
                        .plugin(TestEnvironment.placeDrivePlugin())
                        .awaitConsole("drive enabled", "place: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(3),
                                "wg: welcome",
                                "wg: scenario done");
        for (String id : CASES) {
            script.awaitConsole(id, "place: " + id + ": .*");
        }
        return script.stop().build();
    }

    private static String line(DifferentialRun.Observed side, String id) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(t -> t.startsWith("console: place: " + id + ": "))
                .findFirst()
                .orElse("(missing)");
    }

    @Test
    void aRefusedPlacementLeavesTheSameHandAndGround() throws Exception {
        DifferentialRun.Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());

        SoftAssertions soft = new SoftAssertions();
        for (String id : CASES) {
            String paper = line(result.reference(), id);
            String eris = line(result.eris(), id);
            if (id.equals("roots/refused")) {
                // Paper keeps the roots of the rooted dirt it puts back, which duplicates them.
                soft.assertThat(paper).as(id).endsWith("dropped=[HANGING_ROOTSx1]");
                soft.assertThat(eris)
                        .as(id)
                        .isEqualTo(paper.replace("dropped=[HANGING_ROOTSx1]", "dropped=[]"));
            } else {
                soft.assertThat(eris).as(id).isEqualTo(paper).doesNotContain("(missing)");
            }
        }
        // Two empty grounds would match: the accepted tilling must drop its roots on the reference.
        soft.assertThat(line(result.reference(), "roots/accepted"))
                .endsWith("dropped=[HANGING_ROOTSx1]");
        soft.assertAll();
    }
}
