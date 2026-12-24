// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * WorldGuard 7.0.12 asks {@code Block#getPistonMoveReaction()} for every block an extending piston
 * pushes. A binding without it throws there, and ten failures in the window disable the plugin,
 * which leaves every region unprotected. No player and no region is needed.
 *
 * <p>This fails on Eris until the method exists.
 */
class PistonDisableDifferentialTest {

    private static final int PISTONS = 12;

    @Test
    void pushingPistonsKeepWorldGuardEnabled() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("piston-disable")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .console("forceload add -16 0 15 47", "force loaded")
                        .console(
                                "summon minecraft:marker 0 200 0 {Tags:[\"ready\"]}",
                                "Summoned new .*")
                        .consoleUntil(
                                "execute if entity @e[tag=ready]", "Test passed.*", "Test failed");
        for (int i = 0; i < PISTONS; i++) {
            int z = 3 * i;
            script.console("setblock 0 210 " + z + " minecraft:piston[facing=east]", "Changed.*")
                    .console("setblock 1 210 " + z + " minecraft:stone", "Changed.*")
                    .console("setblock -1 210 " + z + " minecraft:redstone_block", "Changed.*");
        }
        script.consoleUntil(
                "execute if block 2 210 " + 3 * (PISTONS - 1) + " minecraft:stone",
                "Test passed",
                "Test failed");
        FixtureScript built = script.stop().build();

        Result result = DifferentialRun.both(built);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(built.name()))
                .as("no handler failure and no disabled plugin on Eris")
                .isEmpty();
    }
}
