// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-057 track 5 on the pinned Paper reference and on Eris: the {@code cartdrive} fixture calls
 * every member of {@code Minecart} on the seven vanilla carts. Every line must be the same, so none
 * throws where Paper answers.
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
            if (!row.equals("by-class")) {
                assertThat(lines)
                        .contains("carts: " + row + ": shape minecart=true vehicle=true")
                        .containsPattern("carts: " + row + ": .*set maxSpeed=0.8;")
                        .containsPattern("carts: " + row + ": .*set data=minecraft:stone;")
                        .containsPattern("carts: " + row + ": .*legacy-set block=DIRT;");
            }
        }
    }
}
