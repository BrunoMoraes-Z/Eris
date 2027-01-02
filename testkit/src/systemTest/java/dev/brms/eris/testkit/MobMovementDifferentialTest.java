// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track E2: the movement state events on Paper build 133 and on Eris. The bot glides,
 * sneaks and jumps with a horse and lights creepers with real client packets while mobs swim, die,
 * get angry, are stared at and are shot; each row prints what came of it and the events seen.
 */
class MobMovementDifferentialTest {

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("mob-movement-events")
                        .plugin(TestEnvironment.mobMoveDrivePlugin())
                        .awaitConsole("drive enabled", "move: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "move: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static final List<String> LABELS =
            List.of(
                    "start accept",
                    "land accept",
                    "start cancel",
                    "land cancel",
                    "start cancel-stop",
                    "land cancel-stop",
                    "sneak",
                    "horse accept",
                    "horse cancel",
                    "swim accept set",
                    "swim accept",
                    "mob glide accept",
                    "creeper accept",
                    "swim cancel set",
                    "swim cancel",
                    "mob glide cancel",
                    "creeper cancel",
                    "death pose",
                    "anger accept",
                    "anger cancel",
                    "anger edit",
                    "stare accept",
                    "stare cancel",
                    "stare make",
                    "shot accept",
                    "shot cancel",
                    "close stare");

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theMovementEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "start accept: gliding=true",
                    "start cancel: gliding=false",
                    "land cancel-stop: gliding=true",
                    "SNEAKING",
                    "jump 1.0",
                    "ignite true",
                    "pose DYING",
                    "anger PLAYER",
                    "stare cancelled=false",
                    "stare cancelled=true",
                    "escape INDIRECT",
                    "escape STARE",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
