// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-063: the types of container and tile states, the typed furnace and brewing inventories, the
 * detached snapshot inventory and the persistent data of block entities behave as on Paper.
 */
class BlockStateDifferentialTest {

    @Test
    void blockStatesBehaveAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("block-states")
                        .plugin(TestEnvironment.blockStateDrivePlugin())
                        .awaitConsole("enabled", ".*bs: enabled.*")
                        .console("forceload add 898 898 902 902", "force loaded")
                        .consoleUntil(
                                "execute if loaded 900 100 900", "Test passed.*", "Test failed")
                        .console("bs run", "bs: types BARREL = .*");
        for (String line :
                new String[] {
                    "types SHULKER_BOX",
                    "types LIGHT_BLUE_SHULKER_BOX",
                    "types DISPENSER",
                    "types DROPPER",
                    "types CRAFTER",
                    "types FURNACE",
                    "types BLAST_FURNACE",
                    "types SMOKER",
                    "types BREWING_STAND",
                    "types CHEST",
                    "types HOPPER",
                    "types SPAWNER",
                    "types BEACON",
                    "types JUKEBOX",
                    "types LECTERN",
                    "types LIGHT_BLUE_BED",
                    "types STONE",
                    "snapshot",
                    "chest",
                    "furnace",
                    "brewer",
                    "data BARREL",
                    "data FURNACE",
                    "data SPAWNER",
                    "data BEACON",
                    "replaced",
                    "restore BARREL",
                    "live BARREL",
                    "restore CHEST",
                    "live CHEST",
                    "restore FURNACE",
                    "live FURNACE",
                    "recolour",
                    "recolouredit",
                    "recolourlive",
                    "recolour over"
                }) {
            script.awaitConsole(line, "bs: " + line + " = .*");
        }
        script.awaitConsole("done", "bs: done");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(result.eris().observations())
                .containsExactlyElementsOf(result.reference().observations());
        // Both sides agreeing on nothing would prove nothing.
        assertThat(result.eris().observations())
                .extracting(Observation::text)
                .anyMatch(text -> text.contains("types FURNACE = TileState,Container"))
                .anyMatch(text -> text.contains("data SPAWNER = unwritten=null updated=true"))
                .noneMatch(text -> text.contains("= threw "));
        assertThat(QuietLog.ofErisRun("block-states")).as("Eris log").isEmpty();
    }

    /** Spawners, skulls, banners and signs, placed and as item meta. */
    @Test
    void typedBlockStatesBehaveAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("typed-block-states")
                        .plugin(TestEnvironment.blockStateDrivePlugin())
                        .awaitConsole("enabled", ".*bs: enabled.*")
                        .console("forceload add 898 898 904 902", "force loaded")
                        .consoleUntil(
                                "execute if loaded 900 100 900", "Test passed.*", "Test failed")
                        .console("bs typed", "bs: spawner = .*");
        for (String line :
                new String[] {
                    "spawner live",
                    "sign",
                    "sign waxed",
                    "skull",
                    "wither skull",
                    "banner",
                    "item spawner",
                    "item sign",
                    "item shield"
                }) {
            script.awaitConsole(line, "bs: " + line + " = .*");
        }
        script.awaitConsole("done", "bs: typed done")
                // The data of the item itself, as the game stored it.
                .console("data get block 902 100 900 Items", ".*block data.*");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(result.eris().observations())
                .containsExactlyElementsOf(result.reference().observations());
        assertThat(result.eris().observations())
                .extracting(Observation::text)
                .anyMatch(text -> text.contains("after=ZOMBIE/minecraft:zombie delay=55"))
                .noneMatch(text -> text.contains("= threw "));
        assertThat(QuietLog.ofErisRun("typed-block-states")).as("Eris log").isEmpty();
    }
}
