// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I4: a player buckets fish, picks berries, shears a pumpkin and a hive, names mobs,
 * places entities and breaks a boat on Paper build 133 and on Eris. Nothing compared is random:
 * the sweet berries are only compared cancelled or with a list the plugin set.
 */
class ItemUseDifferentialTest {

    private static final String[] LABELS = {
        "cod none",
        "cod cancel",
        "cod edit",
        "axolotl none",
        "vines none",
        "vines cancel",
        "vines edit",
        "bush cancel",
        "bush edit",
        "pumpkin none",
        "pumpkin cancel",
        "pumpkin edit",
        "hive none",
        "hive cancel",
        "hive edit",
        "name none",
        "name cancel",
        "name edit",
        "name other",
        "stand none",
        "stand cancel",
        "crystal none",
        "crystal cancel",
        "cart none",
        "cart cancel",
        "boat none",
        "boat cancel",
        "broken none",
        "broken cancel",
        "broken edit",
    };

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("item-use-events")
                        .plugin(TestEnvironment.itemUseDrivePlugin())
                        .awaitConsole("drive enabled", "itemuse: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "itemuse: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theItemUseEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "PlayerBucketFishEvent COD WATER_BUCKETx1 -> COD_BUCKETx1",
                    "hand=COD_BUCKETx1 'Edited'",
                    "PlayerBucketEntityEvent AXOLOTL",
                    "harvest CAVE_VINES",
                    "out={GLOW_BERRIES=1}",
                    "shear PUMPKIN item=SHEARS",
                    "out={PUMPKIN_SEEDS=4}",
                    "out={HONEYCOMB=3}",
                    "name COW Rex persistent=true",
                    "place ARMOR_STAND",
                    "place END_CRYSTAL",
                    "place MINECART",
                    "place BOAT",
                    "drop BOAT OAK_BOATx1",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
