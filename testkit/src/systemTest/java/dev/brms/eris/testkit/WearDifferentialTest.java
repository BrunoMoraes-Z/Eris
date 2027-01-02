// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I2: item damage and break, shield disable, cooldowns and totems on Paper build 133
 * and on Eris. Riptide needs a client that releases an item and is covered by the GameTests.
 */
class WearDifferentialTest {

    private static final String[] LABELS = {
        "hit none",
        "hit refuse",
        "hit edit",
        "break",
        "break refuse",
        "wolf none",
        "wolf refuse",
        "shield none",
        "shield refuse",
        "shield edit",
        "pearl none",
        "pearl refuse",
        "totem none",
        "totem refuse",
        "no totem",
        "no totem lifted",
    };

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("wear-events")
                        .plugin(TestEnvironment.wearDrivePlugin())
                        .awaitConsole("drive enabled", "wear: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "wear: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theWearEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "hit refuse: IRON_SWORD damage=0 [damage IRON_SWORD 1 of 1]",
                    "hit edit: IRON_SWORD damage=5",
                    "break: none [break IRON_SWORD x1",
                    "entitydamage WOLF WOLF_ARMOR",
                    "shield ZOMBIE 100",
                    "shield edit: [cooldown SHIELD 13, damage SHIELD 12 of 12, shield ZOMBIE 100]",
                    "cooldown ENDER_PEARL 20",
                    "resurrect HAND cancelled=false",
                    "no totem: dead [resurrect null cancelled=true]",
                    "no totem lifted: alive health=1.0",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
