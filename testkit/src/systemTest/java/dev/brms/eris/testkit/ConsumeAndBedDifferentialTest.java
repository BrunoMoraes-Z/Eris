// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-043 track P2b: {@code PlayerItemConsumeEvent}, {@code PlayerBedEnterEvent} and {@code
 * PlayerBedLeaveEvent} on Paper build 133 and on Eris. A real client eats, drinks and clicks a bed.
 */
class ConsumeAndBedDifferentialTest {

    private static final List<String> LABELS =
            List.of(
                    "eat",
                    "eat refused",
                    "eat changed item",
                    "eat replacement",
                    "eat and change hand",
                    "drink milk",
                    "drink refused",
                    "off hand",
                    "bed by day",
                    "bed by day refused",
                    "bed by day forced",
                    "bed at night refused",
                    "bed at night cancelled",
                    "bed at night",
                    "leave in the morning, refused once",
                    "leave on damage",
                    "bed beside a monster",
                    "bed beside a monster forced",
                    "bed too far");

    @Test
    void consumingAndSleepingAreAskedAlikeOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        ActionScripts.script(ActionScripts.drive("consume-bed"), LABELS));

        ActionScripts.requireSame(result);
        ActionScripts.requireOnBoth(
                result,
                "consume item=BREADx3 hand=HAND",
                "consume item=BREADx2 hand=OFF_HAND",
                "enter result=NOT_POSSIBLE_NOW",
                "enter result=OK",
                "enter result=NOT_SAFE",
                "enter result=TOO_FAR_AWAY",
                "cancelled=true",
                "cancelled=false");
    }
}
