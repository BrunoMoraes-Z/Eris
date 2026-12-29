// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track A: a client takes what the prepare events of the anvil, grindstone, smithing and
 * loom decided, edited or refused, and clicks the result of a smithing table. What the events say,
 * the slots and the player's items must be as on Paper build 133.
 */
class StationResultDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "anvil-take",
                    "anvil-edit",
                    "anvil-edit-shift",
                    "anvil-refuse",
                    "anvil-cancel",
                    "grindstone-take",
                    "grindstone-edit-shift",
                    "grindstone-refuse",
                    "smithing-take",
                    "smithing-edit-shift",
                    "smithing-refuse",
                    "smithing-cancel",
                    "loom-take",
                    "loom-refuse",
                    "loom-edit-shift",
                    "cartography-take",
                    "cartography-shift",
                    "cartography-cancel",
                    "cartography-shift-cancel",
                    "cartography-key",
                    "cartography-key-cancel");

    @Test
    void stationResultsAreDecidedAndTakenAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("station-results")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .console("station results", "station: results armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(3), "wg: results done");
        for (String name : CASES) {
            for (String part : List.of("shown", "prepare", "click", "after")) {
                script.awaitConsole(
                        name + "-" + part, "station: result " + name + " " + part + " .*");
            }
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.markdown())
                .contains(
                        "PrepareAnvilEvent",
                        "PrepareSmithingEvent",
                        "PrepareGrindstoneEvent",
                        "PrepareResultEvent",
                        "SmithItemEvent",
                        "CartographyItemEvent");
    }
}
