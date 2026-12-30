// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track B4: the cauldron, moisture, fluid level, sponge and sculk events on Paper build 133
 * and on Eris. The game causes every change (clicks of the client, ticks, console commands), so the
 * rows hold each event and what is left in the world and in the hand.
 */
class LevelChangeDifferentialTest {

    private static final String[] LABELS = {
        "bucket fill",
        "bucket empty",
        "bottle fill",
        "banner wash",
        "shulker wash",
        "fill refused",
        "empty refused",
        "bottle refused",
        "banner refused",
        "edited",
        "burning allowed",
        "burning refused",
        "moisture allowed",
        "moisture refused",
        "fluid allowed",
        "fluid refused",
        "sponge allowed",
        "sponge refused",
        "sponge partly",
        "sculk allowed",
        "sculk refused",
    };

    static FixtureScript levels() {
        FixtureScript.Builder script =
                FixtureScript.named("levels")
                        .plugin(TestEnvironment.levelDrivePlugin())
                        .awaitConsole("drive enabled", "level: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "level: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    @Test
    void theLevelEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(levels());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "reason=BUCKET_FILL entity=PLAYER",
                    "reason=BANNER_WASH",
                    "burning refused: water_cauldron[level=3] first=cauldron",
                    "moisture 312,209,208 farmland[moisture=7]",
                    "fluid 311,209,224",
                    "sponge 322,209,229",
                    "sculk ",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
