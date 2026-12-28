// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track W: the world state and border events on Paper build 133 and on Eris. The game
 * causes everything: console and player commands, the plugin's own {@code World} and {@code
 * WorldBorder} calls and a bed clicked by the client. No driver calls an event.
 */
class WorldStateDifferentialTest {

    private static final String[] LABELS = {
        "save-all",
        "command spawn",
        "same spawn",
        "api spawn",
        "command rule",
        "edited rule",
        "refused rule",
        "refused api rule",
        "player rule",
        "api rule",
        "time add",
        "time set",
        "set time",
        "set full time",
        "edited add",
        "refused set",
        "refused full time",
        "refused night",
        "edited night",
        "command center",
        "command size",
        "command move",
        "api size",
        "api move",
        "edited",
        "instant to move",
        "zero move",
        "refused",
        "reset",
    };

    static FixtureScript events() {
        FixtureScript.Builder script =
                FixtureScript.named("world-state")
                        .plugin(TestEnvironment.worldDrivePlugin())
                        .awaitConsole("drive enabled", "world: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(6),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "world: " + label + ": .*");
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
    void theWorldAndBorderEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(events());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "events=[save world",
                    "command spawn: spawn=20,81,20",
                    "events=[rule randomTickSpeed=5 world=world",
                    "skip COMMAND amount=100",
                    "skip CUSTOM",
                    "refused night: sleeping=true asked=true night=true",
                    "edited night: sleeping=false night=true",
                    "finish world 1000.0 -> 900.0",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
