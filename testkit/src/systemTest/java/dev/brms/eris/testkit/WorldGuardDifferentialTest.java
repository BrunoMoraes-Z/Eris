// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * M4 acceptance of WorldGuard 7.0.12 (roadmap, F5 target list) on top of WorldEdit 7.3.9, used as
 * black boxes.
 */
class WorldGuardDifferentialTest {

    static final FixtureScript ENABLE =
            FixtureScript.named("worldguard-enable")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.worldGuardPlugin())
                    .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                    .awaitConsole("worldedit enabled", ".*Enabling WorldEdit.*")
                    .awaitConsole("worldguard enabled", ".*Enabling WorldGuard.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void worldGuardEnablesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
