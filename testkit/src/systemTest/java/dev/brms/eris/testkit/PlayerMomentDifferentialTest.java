// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track B5: the player state events on Paper build 133 and on Eris. The bot sets spawn
 * points, sleeps, attacks a cow, shoots, gets a recipe, spectates and leaves.
 */
class PlayerMomentDifferentialTest {

    private static final String[] LABELS = {
        "spawn command",
        "spawn cancel",
        "spawn edit",
        "spawn plugin",
        "bed day",
        "bed day cancel",
        "bed night",
        "bed deep refused",
        "attack",
        "attack cancel",
        "attack cooldown cancel",
        "shoot",
        "recipe cancel",
        "recipe",
        "spectate cancel",
        "spectate start",
        "spectate stop cancel",
        "spectate stop",
    };

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("player-moment-events")
                        .plugin(TestEnvironment.momentDrivePlugin())
                        .awaitConsole("drive enabled", "moment: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "moment: " + label + ": .*");
        }
        return script.awaitConsole("closed", "moment: closed ErisBot.*").stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        // Paper patches SleepStatus#update to stay silent when the last sleeper gets up; the game,
        // and so Eris, announces "0 of 1" then.
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains("<sleep.players_sleeping"))
                .toList();
    }

    @Test
    void thePlayerStateEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "set COMMAND",
                    "set PLUGIN",
                    "set BED",
                    "bedfail NOT_POSSIBLE_NOW",
                    "deepsleep",
                    "attack COW will=true",
                    "cooldown COW",
                    "stopusing BOW",
                    "recipe minecraft:crafting_table",
                    "start PLAYER>ARMOR_STAND",
                    "stop ARMOR_STAND",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
