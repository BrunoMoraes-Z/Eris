// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I7: brewing stands, hoppers and a player at composters, campfires and crafters on
 * Paper build 133 and on Eris. Nothing compared is random.
 *
 * <p>Rows that differ by design are asserted apart: a handler that removes the machine (Paper
 * writes the block back), and the ones listed in ADR-071.
 */
class CookingEventDifferentialTest {

    private static final String[] LABELS = {
        "brew none",
        "brew quick",
        "brew removed",
        "hopper none",
        "hopper noraise",
        "hopper removed",
        "compost none",
        "compost cancel",
        "compost noraise",
        "campfire slow",
        "campfire slow broken",
        "campfire quick",
        "campfire quick broken",
        "campfire cancel",
        "campfire cancel broken",
        "campfire edit",
        "campfire edit broken",
        "crafter none",
        "crafter cancel",
        "crafter edit",
        "crafter nothing",
    };

    private static final List<String> OWN_ROWS =
            List.of("cooking: brew removed:", "cooking: hopper removed:");

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("cooking-events")
                        .plugin(TestEnvironment.cookingDrivePlugin())
                        .awaitConsole("drive enabled", "cooking: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "cooking: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    private static List<String> shared(DifferentialRun.Observed side) {
        return rows(side).stream()
                .filter(row -> OWN_ROWS.stream().noneMatch(row::contains))
                .toList();
    }

    @Test
    void theCookingEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(shared(result.eris())).containsExactlyElementsOf(shared(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // A removed machine stays removed, and the item the hopper gave up lies there.
        assertThat(rows(result.eris()))
                .filteredOn(row -> row.contains(OWN_ROWS.get(0)))
                .singleElement()
                .asString()
                .contains("block=AIR held=[]");
        assertThat(rows(result.eris()))
                .filteredOn(row -> row.contains(OWN_ROWS.get(1)))
                .singleElement()
                .asString()
                .contains("block=minecraft:air hopper=[PUMPKIN_PIEx2] out={PUMPKIN_PIE=1}");
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "brew start NETHER_WARTx2 time=400",
                    "CompostItemEvent PUMPKIN_PIE raise=true",
                    "EntityCompostItemEvent PUMPKIN_PIE raise=true entity=PLAYER",
                    "campfire start BEEF time=600",
                    "cook BEEFx1 result=COOKED_BEEFx1",
                    "DIAMOND=3",
                    "craft result=STICKx4",
                    "STICK=4",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
