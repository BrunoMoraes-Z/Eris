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

    /**
     * The M4 acceptance run: GriefPrevention and ChestShop driven as the bot by the {@code
     * protdrive} fixture, which calls the Bukkit events itself and reports each outcome.
     */
    static final FixtureScript SCENARIO =
            FixtureScript.named("protection-scenario")
                    .plugin(TestEnvironment.vaultPlugin())
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.griefPreventionPlugin())
                    .plugin(TestEnvironment.chestShopPlugin())
                    .plugin(TestEnvironment.protdrivePlugin())
                    .awaitConsole("drive enabled", "prot: enabled")
                    .joinAndStay(
                            "ErisBot",
                            java.time.Duration.ofMinutes(4),
                            "prot: welcome",
                            "prot: scenario done")
                    .awaitConsole("set up", "prot: set up.*")
                    .awaitConsole("adminclaims mode ran", "prot: adminclaims mode ran.*")
                    .awaitConsole("admin corner one", "prot: admin corner one.*")
                    .awaitConsole("admin corner two", "prot: admin corner two.*")
                    .awaitConsole("admin claim at centre", "prot: admin claim at centre.*")
                    .awaitConsole("non-owner break inside", "prot: non-owner break inside.*")
                    .awaitConsole("break outside", "prot: break outside.*")
                    .awaitConsole("non-owner place inside", "prot: non-owner place inside.*")
                    .awaitConsole("non-owner container", "prot: non-owner container.*")
                    .awaitConsole("non-owner ignite", "prot: non-owner ignite.*")
                    .awaitConsole("non-owner hit livestock inside", "prot: non-owner hit livestock inside.*")
                    .awaitConsole("private corner one", "prot: private corner one.*")
                    .awaitConsole("private corner two", "prot: private corner two.*")
                    .awaitConsole("private claim at centre", "prot: private claim at centre.*")
                    .awaitConsole("trust ran", "prot: trust ran.*")
                    .awaitConsole("owner break inside", "prot: owner break inside.*")
                    .awaitConsole("balance start", "prot: balance start.*")
                    .awaitConsole("shop create", "prot: shop create.*")
                    .awaitConsole("shop sign", "prot: shop sign.*")
                    .awaitConsole("shop right click", "prot: shop right click.*")
                    .awaitConsole("shop left click", "prot: shop left click.*")
                    .awaitConsole("chest shop create", "prot: chest shop create.*")
                    .awaitConsole("chest shop sign", "prot: chest shop sign.*")
                    .awaitConsole("chest contents", "prot: chest contents.*")
                    .stop()
                    .build();

    @Test
    void griefPreventionAndChestShopDecideTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SCENARIO);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
