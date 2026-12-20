// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * M3 acceptance of EssentialsX (roadmap, F5 target list): the real EssentialsX and EssentialsXSpawn
 * (2.21.0, used as black boxes) enable on Paper and on Eris, a player joins, and the console
 * answers the same to a few commands. A difference, or a plugin that does not enable, is a finding
 * about Eris: the unsupported-method errors name what is missing.
 */
class EssentialsDifferentialTest {

    static final FixtureScript ESSENTIALS =
            FixtureScript.named("essentials")
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.essentialsSpawnPlugin())
                    .awaitConsole("essentials enabled", ".*Enabled Essentials.*")
                    .awaitConsole("spawn enabled", ".*Enabled EssentialsSpawn.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void essentialsBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
