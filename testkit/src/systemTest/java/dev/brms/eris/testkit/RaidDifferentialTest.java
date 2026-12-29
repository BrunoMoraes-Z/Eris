// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track R: the raid events on Paper build 133 and on Eris. The game causes everything: a
 * village a villager makes, the bot's Bad Omen, the raid's own waves and the difficulty. No driver
 * calls an event.
 */
class RaidDifferentialTest {

    private static final String[] LABELS = {
        "refused", "victory", "celebrated", "first wave", "members", "peace",
    };

    static FixtureScript events() {
        FixtureScript.Builder script =
                FixtureScript.named("raids")
                        .plugin(TestEnvironment.raidDrivePlugin())
                        .awaitConsole("drive enabled", "raid: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "raid: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                // Two advancements of one tick are announced in either order, on either side.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.advancement"))
                .toList();
    }

    @Test
    void theRaidEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(events());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "refused: omen=false events=[trigger ErisBot world",
                    "wave leader=true",
                    "members: member raid=true wave=1 leads=true",
                    "set=true listed=false unset=true",
                    "victory: hero=true",
                    "finish winners=[ErisBot]",
                    "stop FINISHED",
                    "stop PEACE",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
