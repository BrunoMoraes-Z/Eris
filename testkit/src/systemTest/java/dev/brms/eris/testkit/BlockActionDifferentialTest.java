// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track B6: TNT priming, the bell events, note blocks, placement checks and break progress
 * on Paper build 133 and on Eris. The game causes every change, so the rows hold the events and
 * what is left in the world and in the hand. Fire spread is random and is covered by the GameTests.
 *
 * <p>One row differs by design: when only Paper's {@code TNTPrimeEvent} refuses a lighter, Paper
 * answers {@code FAIL}, so the game goes on to use the item and lights a fire on the TNT. Eris ends
 * the use, and the lighter is not worn.
 */
class BlockActionDifferentialTest {

    private static final String[] LABELS = {
        "redstone none",
        "redstone bukkit",
        "redstone paper",
        "lighter none",
        "lighter bukkit",
        "lighter paper",
        "explosion none",
        "explosion bukkit",
        "arrow none",
        "arrow bukkit",
        "arrow paper",
        "dispenser none",
        "dispenser bukkit",
        "bell none",
        "bell ring",
        "resonate none",
        "resonate reveal",
        "note none",
        "note note",
        "note edit",
        "place STONE none",
        "place TORCH none",
        "place STONE build",
        "place TORCH build",
        "dig",
    };

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("block-actions")
                        .plugin(TestEnvironment.primeDrivePlugin())
                        .awaitConsole("drive enabled", "prime: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "prime: " + label + ": .*");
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

    private static final String OWN_ROW = "prime: lighter paper:";

    private static List<String> shared(DifferentialRun.Observed side) {
        return rows(side).stream().filter(row -> !row.contains(OWN_ROW)).toList();
    }

    @Test
    void theBlockActionEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(shared(result.eris())).containsExactlyElementsOf(shared(result.reference()));
        assertThat(rows(result.eris()))
                .filteredOn(row -> row.contains(OWN_ROW))
                .singleElement()
                .asString()
                .contains("TNT primed=0 inventory=[FLINT_AND_STEELx1/0]");
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "cause=REDSTONE",
                    "cause=PLAYER",
                    "cause=EXPLOSION",
                    "cause=PROJECTILE",
                    "cause=DISPENSER",
                    "reason=ITEM",
                    "ring BellRingEvent",
                    "resonate 1",
                    "reveal PILLAGER",
                    "note BASS_DRUM",
                    "canbuild ",
                    "progress ",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
