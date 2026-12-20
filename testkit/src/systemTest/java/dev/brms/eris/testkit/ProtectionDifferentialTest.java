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
                    .awaitConsole(
                            "vault hooked the economy",
                            ".*\\[Vault\\] \\[Economy\\] Essentials Economy hooked.*")
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    .awaitConsole(
                            "griefprevention enabled", ".*\\[GriefPrevention\\] Boot finished.*")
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
     * The M4 acceptance run of GriefPrevention: the {@code protdrive} fixture drives the bot (an
     * administrative claim and a private claim made with the golden shovel, a non-owner refused to
     * break, place, open a container, and {@code /trust}); it calls the Bukkit events itself (the
     * game-side firing is covered by the platform's GameTests) and reports every outcome together
     * with what the plugins told the player.
     */
    static final FixtureScript GRIEFPREVENTION =
            FixtureScript.named("protection-griefprevention")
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
                    .awaitConsole("private corner one", "prot: private corner one.*")
                    .awaitConsole("private corner two", "prot: private corner two.*")
                    .awaitConsole("private claim at centre", "prot: private claim at centre.*")
                    .awaitConsole("trust ran", "prot: trust ran.*")
                    .awaitConsole("owner break inside", "prot: owner break inside.*")
                    .stop()
                    .build();

    /**
     * Open gaps, found by this very run (docs/PLUGIN-ROADMAP.md, M4 status): GriefPrevention
     * protects livestock by {@code instanceof Animals} and the entity sub-interfaces do not exist
     * yet; ChestShop's sign handler now runs (the {@code BlockData} sign interfaces exist) but its
     * pre-creation checks end in {@code Block#breakNaturally} and {@code Chunk#getTileEntities},
     * which are not implemented. Five differences remain on this script.
     */
    static final FixtureScript CHESTSHOP_AND_LIVESTOCK =
            FixtureScript.named("protection-chestshop")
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
                    .awaitConsole(
                            "non-owner hit livestock inside",
                            "prot: non-owner hit livestock inside.*")
                    .awaitConsole("non-owner hit wolf inside", "prot: non-owner hit wolf inside.*")
                    .awaitConsole("balance start", "prot: balance start.*")
                    .awaitConsole("shop create", "prot: shop create.*")
                    .awaitConsole("shop sign", "prot: shop sign.*")
                    .awaitConsole("shop right click", "prot: shop right click cancelled.*")
                    .awaitConsole("shop left click", "prot: shop left click cancelled.*")
                    .awaitConsole("shop right click again", "prot: shop right click again.*")
                    .awaitConsole("chest shop create", "prot: chest shop create.*")
                    .awaitConsole("chest shop sign", "prot: chest shop sign.*")
                    .awaitConsole("chest stock", "prot: chest dirt=.*")
                    .awaitConsole("owner balance start", "prot: owner balance start.*")
                    .awaitConsole("chest right click", "prot: chest right click cancelled.*")
                    .awaitConsole("chest after right", "prot: chest dirt after right click=.*")
                    .awaitConsole("owner after right", "prot: owner balance after right click=.*")
                    .awaitConsole("chest left click", "prot: chest left click cancelled.*")
                    .awaitConsole("chest after left", "prot: chest dirt after left click=.*")
                    .awaitConsole("owner after left", "prot: owner balance after left click=.*")
                    .awaitConsole("chest right click again", "prot: chest right click again.*")
                    .awaitConsole(
                            "chest after right again", "prot: chest dirt after right click again.*")
                    .awaitConsole("refused creation", "prot: refused creation.*")
                    .awaitConsole("direct break", "prot: direct break.*")
                    .awaitConsole("sqlite", "prot: sqlite.*")
                    .stop()
                    .build();

    @Test
    void griefPreventionDecidesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(GRIEFPREVENTION);
        System.out.println(result.markdown());

        result.requireMatch();
    }

    @Test
    void chestShopAndLivestockDecideTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(CHESTSHOP_AND_LIVESTOCK);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
