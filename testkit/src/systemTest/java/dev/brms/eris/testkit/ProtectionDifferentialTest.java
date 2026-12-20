// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * M4 acceptance of GriefPrevention 16.18.5 and ChestShop 3.12.2 (roadmap, F5 target list), used as
 * black boxes: each plugin enables on Paper and on Eris, with Vault resolving the EssentialsX
 * economy, and a player joins. A difference, or a plugin that does not enable, is a finding about
 * Eris: the unsupported-method errors name what is missing.
 */
class ProtectionDifferentialTest {

    static final FixtureScript ENABLE =
            FixtureScript.named("protection-enable")
                    .plugin(TestEnvironment.vaultPlugin())
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.griefPreventionPlugin())
                    .plugin(TestEnvironment.chestShopPlugin())
                    .awaitConsole("vault hooked the economy", ".*\\[Vault\\] \\[Economy\\] Essentials Economy hooked.*")
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    .awaitConsole("griefprevention enabled", ".*\\[GriefPrevention\\] Boot finished.*")
                    .awaitConsole("chestshop enabled", ".*\\[ChestShop\\] Vault loaded!.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void theProtectionPluginsEnableTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
