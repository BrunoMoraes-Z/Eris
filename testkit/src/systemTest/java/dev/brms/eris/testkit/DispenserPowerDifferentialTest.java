// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * A dispenser a plugin sets up and powers, on the pinned Paper reference and on Eris: near the
 * spawn with nobody online, and beside a player away from it.
 */
class DispenserPowerDifferentialTest {

    @Test
    void aPoweredDispenserFiresAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("dispenser-power")
                        .plugin(TestEnvironment.rocketDrivePlugin())
                        .awaitConsole("enabled", "rockets: enabled")
                        .console("rocketdrive 8 8", "rockets: done 8,8");
        for (String row : new String[] {"8,8 rocket ticks", "8,8 stone ticks"}) {
            script.awaitConsole(row, "rockets: " + row + ".*");
        }
        script.join("ErisBot").console("rocketdrive 114 99", "rockets: done 114,99");
        for (String row : new String[] {"114,99 rocket ticks", "114,99 stone ticks"}) {
            script.awaitConsole(row, "rockets: " + row + ".*");
        }
        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());
        result.requireMatch();
    }
}
