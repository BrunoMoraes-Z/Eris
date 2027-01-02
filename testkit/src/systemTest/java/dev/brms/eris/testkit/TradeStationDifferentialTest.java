// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I6: a client takes trades and works an anvil, a stonecutter, a loom and a beacon
 * while a plugin watches, refuses and changes. What the events say and what the windows, the player
 * and the blocks hold must be as on Paper build 133. The anvil breaks by chance, so each anvil case
 * repairs until it did.
 */
class TradeStationDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "click",
                    "shift",
                    "number",
                    "offhand",
                    "drop",
                    "cancel-click",
                    "cancel-shift",
                    "cancel-number",
                    "cancel-drop",
                    "cancel-third",
                    "unrewarded",
                    "cheaper",
                    "full",
                    "edit-price",
                    "edit-price-shift",
                    "edit-uses",
                    "edit-cancel",
                    "edit-replace",
                    "anvil-watch",
                    "anvil-cancel",
                    "anvil-damaged",
                    "anvil-broken",
                    "cutter-watch",
                    "cutter-cancel",
                    "cutter-replace",
                    "cutter-unoffered",
                    "loom-watch",
                    "loom-cancel",
                    "loom-replace",
                    "beacon-watch",
                    "beacon-cancel",
                    "beacon-change",
                    "beacon-keep");

    @Test
    void tradesAndStationsAreAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("trade-station")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .console("station i6", "station: i6 armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(8), "wg: i6 done");
        for (String name : CASES) {
            for (String part : List.of("event", "after")) {
                script.awaitConsole(name + "-" + part, "station: i6 " + name + " " + part + " .*");
            }
        }

        script.collectConsole("i6 [a-z]+ effect [a-z]+");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Both sides could agree on nothing: the events must really have been raised.
        assertThat(result.markdown())
                .containsPattern("i6 click event 1 PlayerTradeEvent villager=WANDERING_TRADER")
                .containsPattern("i6 edit-uses after .* uses=5 max=20 price=3 xp=5")
                .containsPattern("i6 anvil-watch event state=CHIPPED")
                .containsPattern("i6 cutter-watch event 1 \\[")
                .containsPattern("i6 loom-watch event 1 \\[")
                .containsPattern("i6 beacon-watch event 1 \\[")
                .contains("i6 watch effect speed")
                .contains("i6 cancel effect none");
    }
}
