// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track T: a client picks trades of a wandering trader while a plugin watches, refuses,
 * closes the window or changes the payment. What the event says, the payment slots and the player's
 * items must be as on Paper build 133.
 */
class TradeSelectDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "watch",
                    "second",
                    "change",
                    "cancel",
                    "cancel-second",
                    "outside",
                    "closed",
                    "taken",
                    "given");

    @Test
    void tradesAreSelectedAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("trade-select")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .console("station trades", "station: trades armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(3), "wg: trades done");
        for (String name : CASES) {
            for (String part : List.of("event", "after", "returned")) {
                script.awaitConsole(
                        name + "-" + part, "station: trade " + name + " " + part + " .*");
            }
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Both sides could agree on nothing: the watched case must really have paid.
        assertThat(result.markdown())
                .containsPattern("trade watch event \\[index=0 ")
                .containsPattern("trade watch after size=3 0:EMERALDx20 ")
                .containsPattern("trade cancel event \\[.*wanderer=true .*recipe=BREADx6\\]");
    }
}
