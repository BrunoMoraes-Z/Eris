// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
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
        assertThat(
                        QuietLog.ofErisRun(
                                result.script().name(),
                                List.of(
                                        KnownLogs.ESSENTIALS_SERVER_NOTICE,
                                        KnownLogs.ESSENTIALS_UPDATE_CHECK,
                                        KnownLogs.ESSENTIALS_SLOW_UPDATE_CHECK)))
                .as("Eris log")
                .isEmpty();
    }

    /**
     * The M4 acceptance run of GriefPrevention: the {@code protdrive} fixture drives the bot (an
     * administrative claim and a private claim made with the golden shovel, a non-owner refused to
     * break, place, open a container, and {@code /trust}); it calls the Bukkit events itself (the
     * game-side firing is covered by the platform's GameTests) and reports every outcome together
     * with what the plugins told the player.
     */
    static FixtureScript griefPrevention(boolean granted) {
        return base(
                        granted
                                ? "protection-griefprevention-granted"
                                : "protection-griefprevention",
                        granted)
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
                .awaitConsole("non-owner wall torch", "prot: non-owner wall torch.*")
                .awaitConsole("non-owner container", "prot: non-owner container.*")
                .awaitConsole("non-owner ignite", "prot: non-owner ignite.*")
                .awaitConsole("private corner one", "prot: private corner one.*")
                .awaitConsole("private corner two", "prot: private corner two.*")
                .awaitConsole("private claim at centre", "prot: private claim at centre.*")
                .awaitConsole("trust ran", "prot: trust ran.*")
                .awaitConsole("owner break inside", "prot: owner break inside.*")
                .awaitConsole("claim bottoms", "prot: claim bottoms .*")
                .stop()
                .build();
    }

    /**
     * Livestock, tamed pets, a player-shot arrow and an arrow without a shooter (ADR-025), then the
     * ChestShop shops. A dispenser-fired arrow with a real {@code BlockProjectileSource} is not
     * covered: it is deferred (ADR-025 decision 6) and the fixture cannot launch one.
     */
    static FixtureScript chestShopAndLivestock(boolean granted) {
        return base(granted ? "protection-chestshop-granted" : "protection-chestshop", granted)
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
                        "non-owner hit livestock inside", "prot: non-owner hit livestock inside.*")
                .awaitConsole("non-owner hit wolf inside", "prot: non-owner hit wolf inside.*")
                .awaitConsole("pet state", "prot: pet state.*")
                .awaitConsole(
                        "non-owner hit tamed wolf inside",
                        "prot: non-owner hit tamed wolf inside.*")
                .awaitConsole("owner hit own wolf inside", "prot: owner hit own wolf inside.*")
                .awaitConsole("arrow shooter", "prot: arrow shooter is bot.*")
                .awaitConsole(
                        "player arrow hit livestock inside",
                        "prot: player arrow hit livestock inside.*")
                .awaitConsole(
                        "unshot arrow hit livestock inside",
                        "prot: unshot arrow hit livestock inside.*")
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
                .awaitConsole("shop support lost", "prot: shop support lost.*")
                .awaitConsole("sqlite", "prot: sqlite.*")
                .stop()
                .build();
    }

    /**
     * The start of a script. With {@code granted} the Eris run grants both plugins Minecraft
     * access, which turns the CraftBukkit facade on (ADR-012); the plugins need none, but their
     * decisions must not depend on whether the facade is on (ADR-036 item 7: the facade's entities
     * keep the {@code Animals}, {@code Tameable} and {@code Projectile} interfaces).
     */
    private static FixtureScript.Builder base(String name, boolean granted) {
        FixtureScript.Builder builder = FixtureScript.named(name);
        if (granted) {
            builder.prepare((target, dir) -> {
                if (target == DifferentialRun.Target.ERIS) {
                    ErisTomlFixture.grantNms(dir, "GriefPrevention", "ChestShop");
                }
            });
        }
        return builder;
    }

    /** The scenario runs log nothing beyond what EssentialsX prints by itself. */
    private static void requireAQuietLog(Result result) throws java.io.IOException {
        assertThat(
                        QuietLog.ofErisRun(
                                result.script().name(),
                                List.of(
                                        KnownLogs.ESSENTIALS_SERVER_NOTICE,
                                        KnownLogs.ESSENTIALS_UPDATE_CHECK,
                                        KnownLogs.ESSENTIALS_SLOW_UPDATE_CHECK)))
                .as("Eris log")
                .isEmpty();
    }

    /**
     * On claim creation GriefPrevention reads the containers' loot tables and chunk snapshots to
     * extend the claim down to what players built below it (ADR-022 Amendment E). The runs match
     * line by line, so the bottoms are Paper's. A container without a pending loot table is found
     * through its tile entity and the claim stops at its Y (chest -62, barrel -61); a block found
     * in the snapshot takes the claim one layer below it (planks at -59, bottom -60). The fourth
     * claim has nothing buried, and the fixture cleared the bottom eight layers (-64 to -57) of the
     * claim chunks, so it stops above them.
     */
    private static void requireTheClaimsToReachTheBuildings(Result result) {
        result.requireMatch();
        java.util.regex.Matcher bottoms =
                java.util.regex.Pattern.compile(
                                "claim bottoms planks=-60 chest=-62 barrel=-61 bare=(-?\\d+)")
                        .matcher(result.markdown());
        assertThat(bottoms.find()).as("claim bottoms line").isTrue();
        System.out.println(bottoms.group());
        assertThat(Integer.parseInt(bottoms.group(1))).as("bare claim").isGreaterThan(-57);
    }

    /**
     * The events of ADR-064 and ADR-065 across the border of an administrative claim, with every
     * action done by the game: a dispenser's bone meal on a sapling and on grass, and the arrow and
     * the splash potion of a player who has no trust there.
     */
    @Test
    void griefPreventionGuardsItsBorderAgainstGrowthAndProjectiles() throws Exception {
        FixtureScript.Builder script =
                EventScripts.drive("protection-events", "griefprevention")
                        .plugin(TestEnvironment.vaultPlugin())
                        .plugin(TestEnvironment.essentialsPlugin())
                        .plugin(TestEnvironment.griefPreventionPlugin());
        Result result =
                DifferentialRun.both(
                        EventScripts.script(
                                script,
                                List.of(
                                        "tree at the border",
                                        "tree far from the border",
                                        "grass at the border",
                                        "chorus inside",
                                        "splash inside",
                                        "water inside",
                                        "exp inside",
                                        "chorus outside",
                                        "splash outside",
                                        "water outside",
                                        "exp outside")));
        EventScripts.requireSame(result);
        EventScripts.requireOnBoth(
                result,
                "tree at the border: root=SPRUCE_SAPLING crossed=false",
                "tree far from the border: root=SPRUCE_LOG",
                "grass at the border: west=false east=false",
                "chorus inside: flower=CHORUS_FLOWER",
                "chorus outside: flower=AIR",
                "splash inside: poisoned=false",
                "splash outside: poisoned=true",
                "water inside: hurt=\\w+",
                "water outside: hurt=true",
                "exp inside: orbs=\\w+",
                "exp outside: orbs=true");
        requireAQuietLog(result);
    }

    @Test
    void griefPreventionDecidesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention(false));
        System.out.println(result.markdown());

        requireTheClaimsToReachTheBuildings(result);
        requireAQuietLog(result);
    }

    @Test
    void chestShopAndLivestockDecideTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(chestShopAndLivestock(false));
        System.out.println(result.markdown());

        result.requireMatch();
        requireAQuietLog(result);
    }

    @Test
    void griefPreventionDecidesTheSameWithTheFacadeOn() throws Exception {
        Result result = DifferentialRun.both(griefPrevention(true));
        System.out.println(result.markdown());

        requireTheClaimsToReachTheBuildings(result);
        requireAQuietLog(result);
    }

    @Test
    void chestShopAndLivestockDecideTheSameWithTheFacadeOn() throws Exception {
        Result result = DifferentialRun.both(chestShopAndLivestock(true));
        System.out.println(result.markdown());

        result.requireMatch();
        requireAQuietLog(result);
    }
}
