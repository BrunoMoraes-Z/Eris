// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I5: dispensers, droppers, armour, pistons, water and the vault display on Paper
 * build 133 and on Eris. Redstone and the game cause everything, so the rows hold the events and
 * what is left. The vault's loot needs a click of a client and is covered by the GameTests.
 *
 * <p>One row differs by design: a refused armour event. Paper then drops the piece through the
 * plain dispense behaviour, asking again; Eris leaves it in the dispenser.
 */
class DispenseEventDifferentialTest {

    private static final String[] LABELS = {
        "dispenser none",
        "dispenser pre",
        "dispenser cancel",
        "dispenser empty",
        "dispenser silent",
        "dropper none",
        "dropper pre",
        "dropper cancel",
        "dropper empty",
        "dropper silent",
        "armor none",
        "armor pre",
        "armor edit",
        "armor cancel",
        "saddle none",
        "saddle cancel",
        "piston none",
        "piston drops",
        "water none",
        "water drops",
        "vault",
    };

    private static final String OWN_ROW = "dispense: armor cancel:";

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("dispense-events")
                        .plugin(TestEnvironment.dispenseDrivePlugin())
                        .awaitConsole("drive enabled", "dispense: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "dispense: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    private static List<String> shared(DifferentialRun.Observed side) {
        return rows(side).stream().filter(row -> !row.contains(OWN_ROW)).toList();
    }

    @Test
    void theDispenseEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(shared(result.eris())).containsExactlyElementsOf(shared(result.reference()));
        assertThat(rows(result.eris()))
                .filteredOn(row -> row.contains(OWN_ROW))
                .singleElement()
                .asString()
                .contains("held=[IRON_CHESTPLATEx1] lying=[] worn=[chest=AIR]");
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "pre COBBLESTONEx5 slot=0",
                    "failed effect=true",
                    "BlockDispenseArmorEvent IRON_CHESTPLATEx1 target=ARMOR_STAND",
                    "chest=DIAMOND_CHESTPLATE",
                    "saddle=true",
                    "broke ",
                    "DIAMONDx3",
                    "vault display",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
