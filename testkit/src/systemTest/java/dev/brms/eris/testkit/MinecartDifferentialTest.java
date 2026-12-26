// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-057 track 5 on the pinned Paper reference and on Eris: the {@code cartdrive} fixture calls
 * every member of {@code Minecart} on the seven vanilla carts. Every line must be the same, so none
 * throws where Paper answers. ADR-062 (tracks V0 and V1) adds the boats, the egg, the inventory of
 * a container entity and {@code leaveVehicle}.
 */
class MinecartDifferentialTest {

    private static final String[] ROWS = {
        "MINECART",
        "CHEST_MINECART",
        "FURNACE_MINECART",
        "TNT_MINECART",
        "HOPPER_MINECART",
        "SPAWNER_MINECART",
        "COMMAND_BLOCK_MINECART",
        "by-class",
        "BOAT",
        "CHEST_BOAT",
        "egg",
        "cart-inventory",
        "leave",
    };

    @Test
    void theMinecartMembersAnswerAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("minecart-members")
                        .plugin(TestEnvironment.cartDrivePlugin())
                        .awaitConsole("enabled", "carts: enabled")
                        .console("cartdrive", "carts: done yes");
        for (String row : ROWS) {
            script.awaitConsole(row, "carts: " + row + ": .*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Equal lines alone would also pass if both failed: what each side must have shown.
        String lines = result.markdown();
        assertThat(lines).doesNotContain(" threw ").contains("carts: by-class: cart=MINECART ");
        for (String row : ROWS) {
            if (row.endsWith("MINECART")) {
                assertThat(lines)
                        .contains("carts: " + row + ": shape minecart=true vehicle=true")
                        .containsPattern("carts: " + row + ": .*set maxSpeed=0.8;")
                        .containsPattern("carts: " + row + ": .*set data=minecraft:stone;")
                        .containsPattern("carts: " + row + ": .*legacy-set block=DIRT;");
            }
        }
        assertThat(lines)
                .contains("carts: BOAT: shape boat=true chest=false vehicle=true holder=false")
                .contains("carts: CHEST_BOAT: shape boat=true chest=true vehicle=true holder=true")
                .contains("carts: egg: spawn=EGGx1;")
                .containsPattern(
                        "carts: leave: alone=false; mounted=true; left=true; inside=false;")
                .containsPattern(
                        "carts: cart-inventory: CHEST_MINECART=27 CHEST DIAMONDx3 holder=true");
    }
}
