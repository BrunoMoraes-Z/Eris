// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I3: the shot events on Paper build 133 and on Eris. The bot throws, places rockets,
 * boosts, shoots a bow, loads a crossbow and is struck by an arrow with real client packets, and
 * each row prints what the inventory ends with and the events seen.
 */
class ShotDifferentialTest {

    private static final List<String> LABELS = labels();

    private static List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (String item :
                new String[] {
                    "snowball",
                    "egg",
                    "experience_bottle",
                    "splash_potion",
                    "ender_pearl",
                    "wind_charge",
                    "trident",
                    "rocket"
                }) {
            for (String mode : new String[] {"accept", "cancel", "keep", "spawn"}) {
                labels.add(item + " " + mode);
            }
        }
        for (String mode : new String[] {"accept", "cancel", "keep"}) {
            labels.add("boost " + mode);
            labels.add("crossbow " + mode);
            labels.add("multishot " + mode);
            labels.add("crossbow " + mode + " fired");
            labels.add("multishot " + mode + " fired");
        }
        for (String mode : new String[] {"accept", "cancel-plain", "cancel-all"}) {
            labels.add("bow " + mode);
        }
        for (String mode : new String[] {"accept", "cancel", "edit"}) {
            labels.add("struck " + mode);
        }
        return labels;
    }

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("shot-events")
                        .plugin(TestEnvironment.shotDrivePlugin())
                        .awaitConsole("drive enabled", "shot: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "shot: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theShotEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.bothTogetherIfTheyFit(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "snowball accept: SNOWBALL=2",
                    "snowball cancel: SNOWBALL=3",
                    "snowball keep: SNOWBALL=3",
                    "trident accept: TRIDENT=0",
                    "trident cancel: TRIDENT=1 damage=-1",
                    "rocket accept: FIREWORK_ROCKET=2",
                    "crossbow accept fired: 1",
                    "crossbow cancel fired: 0",
                    "crossbow keep: ARROW=5",
                    "crossbow keep fired: 1",
                    "multishot accept fired: 3",
                    "boost cancel: FIREWORK_ROCKET=3 [boost",
                    "bow cancel-all: ARROW=5 SPECTRAL_ARROW=5",
                    "arrows 0>1",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
