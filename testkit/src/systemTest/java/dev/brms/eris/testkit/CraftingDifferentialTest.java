// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track X and ADR-069 section 2: a plugin reads the recipes, and a client takes the result
 * of the crafting table and of its own grid by click, shift-click, number key and drop, with the
 * result left alone, refused, made up or the click cancelled. What the events say and where the
 * items end up must be as on Paper build 133.
 */
class CraftingDifferentialTest {

    private static final List<String> WAYS =
            List.of(
                    "click",
                    "shift",
                    "key",
                    "drop",
                    "drop-all",
                    "refused-click",
                    "refused-shift",
                    "custom-click",
                    "custom-shift",
                    "cancelled",
                    "close");

    @Test
    void craftingIsSeenAndPaidAsOnPaper() throws Exception {
        List<String> cases = new ArrayList<>();
        for (String at : List.of("table-", "own-")) {
            WAYS.forEach(way -> cases.add(at + way));
        }
        cases.add("table-cake");
        cases.add("table-honey");

        FixtureScript.Builder script =
                FixtureScript.named("crafting")
                        .plugin(TestEnvironment.craftDrivePlugin())
                        .awaitConsole("enabled", "craft: enabled")
                        .console("craftdrive start", "craft: armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(4), "wg: craft done")
                        .awaitConsole("iterator", "craft: iterator .*");
        for (String name :
                List.of(
                        "oak_planks",
                        "stick",
                        "cake",
                        "iron_ingot_from_blasting_raw_iron",
                        "stone_slab_from_stone_stonecutting",
                        "netherite_sword_smithing",
                        "coast_armor_trim_smithing_template_smithing_trim",
                        "armor_dye",
                        "nothing")) {
            script.awaitConsole("recipe-" + name, "craft: recipe " + name + " .*");
        }
        for (String type : List.of("STICK", "CAKE", "IRON_INGOT")) {
            script.awaitConsole("for-" + type, "craft: for " + type + " .*");
        }
        for (String name : cases) {
            for (String part : List.of("shown", "prepare", "clicks", "after")) {
                script.awaitConsole(name + "-" + part, "craft: case " + name + " " + part + " .*");
            }
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Both servers agreeing is not enough: a case that raised nothing agrees too.
        assertThat(result.markdown()).contains("CraftItemEvent", "view=CRAFTING", "view=WORKBENCH");
    }
}
