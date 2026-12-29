// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 tracks B and M on the pinned Paper reference and on Eris: {@code FurnaceBurnEvent},
 * {@code FurnaceStartSmeltEvent}, {@code FurnaceSmeltEvent}, {@code BrewingStandFuelEvent}, {@code
 * BrewEvent} and {@code FurnaceExtractEvent}, with the items left after each cancel and edit. A
 * cancelled burn is asked again each tick on both.
 */
class FurnaceDifferentialTest {

    @Test
    void furnacesAndBrewingStandsAnswerAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("furnace")
                        .plugin(TestEnvironment.furnaceDrivePlugin())
                        .awaitConsole("enabled", "furnace: enabled")
                        .console("furnacedrive", "furnace: armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(3), "wg: furnaces done");
        for (String name : List.of("untouched", "cancel", "zero", "keep", "unlit-keep", "short")) {
            script.awaitConsole("burn " + name, "furnace: burn " + name + " lit=.*");
        }
        for (String name : List.of("untouched", "cancel", "zero", "five", "keep")) {
            script.awaitConsole("fuel " + name, "furnace: fuel " + name + " powder=.*");
        }
        for (String name : List.of("untouched", "cancel", "edit", "clear")) {
            script.awaitConsole("brew " + name, "furnace: brew " + name + " slots=.*");
        }
        for (String name : List.of("untouched", "cancel", "edit", "no-stack", "quick", "blast")) {
            script.awaitConsole("smelt " + name, "furnace: smelt " + name + " input=.*");
        }
        for (int mode : new int[] {0, 1, 2, 4}) {
            script.awaitConsole("take " + mode, "furnace: take " + mode + " output=.*");
        }
        script.awaitConsole("breaks", "furnace: breaks .*");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Equal lines alone would also pass if neither side fired.
        assertThat(result.markdown())
                .contains("furnace: burn untouched lit=true", "fuel=COALx2", "furnace: breaks 0")
                .containsPattern("furnace: brew edit slots=\\[.*DIAMONDx3")
                .containsPattern("furnace: take 0 .*ErisBot/NETHERITE_SCRAPx2/4")
                .containsPattern("furnace: take 2 output=- events=\\[\\]")
                // InventoryBlockStartEvent, heard through the furnace's start (ADR-071).
                .containsPattern("smelt untouched .*parents=2 parent=blockstart RAW_IRONx2")
                .containsPattern(
                        "furnace: smelt edit input=RAW_IRONx1 output=DIAMONDx2 starts=1 smelts=1")
                .contains("BlastingRecipe minecraft:iron_ingot_from_blasting_raw_iron");
    }
}
