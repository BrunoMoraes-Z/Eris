// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track L: {@code LootGenerateEvent} on Paper build 133 and on Eris. The game rolls every
 * table (a player's click, console commands, a hopper) with a fixed seed, so the rows hold the
 * event and the slots each container ends with.
 */
class LootDifferentialTest {

    private static final String[] LABELS = {
        "player opens",
        "player opens again",
        "command",
        "command again",
        "edited",
        "set loot",
        "refused",
        "after refusal",
        "handler writes",
        "handler breaks",
        "hopper",
        "double left",
        "double right",
        "minecart",
        "destroy unopened",
        "destroy refused",
        "kill minecart",
    };

    static FixtureScript loot() {
        FixtureScript.Builder script =
                FixtureScript.named("loot")
                        .plugin(TestEnvironment.lootDrivePlugin())
                        .awaitConsole("drive enabled", "loot: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(6),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "loot: " + label + ": .*");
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
    void theLootEventIsTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(loot());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "entity=PLAYER holder=Chest@320,216",
                    "edited: [0:DIAMONDx1",
                    "refused: [26:STICKx1] events=[loot",
                    "handler breaks: AIR dropped=[CHESTx1]",
                    "holder=CHEST_MINECART",
                    "destroy refused: dropped={CHEST=1}",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
