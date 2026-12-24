// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-044: item entities and death drops, with the real GriefPrevention 16.18.5 on Paper build 133
 * and on Eris. Only the game acts ({@code /kill}, {@code /summon}, {@code /tp}, hoppers); the
 * fixture reads. Compared are sets and counts, never orders or the number of merge questions.
 */
class ItemProtectionDifferentialTest {

    /** The test world has PvP on, and GriefPrevention locks death drops there only on request. */
    private static final String LOCK_DROPS =
            "GriefPrevention:\n"
                    + "  ProtectItemsDroppedOnDeath:\n"
                    + "    PvPWorlds: true\n"
                    + "    NonPvPWorlds: true\n";

    private static final String WARNING = "Eris does not support that yet";

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("item-" + scenario)
                .plugin(TestEnvironment.itemDrivePlugin())
                .file("plugins/ItemDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "item: enabled");
    }

    private static FixtureScript.Builder walk(FixtureScript.Builder script) {
        return script.joinAndWalk(
                "ErisBot", Duration.ofMinutes(8), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, String... labels) {
        for (String label : labels) {
            script.awaitConsole(label, "item: " + label + ":.*");
        }
        return script.stop().build();
    }

    static FixtureScript lock() {
        return lock(drive("lock"));
    }

    private static FixtureScript lock(FixtureScript.Builder start) {
        return script(
                walk(
                        start.plugin(TestEnvironment.griefPreventionPlugin())
                                .file("plugins/GriefPreventionData/config.yml", LOCK_DROPS)
                                .hold("Stranger")),
                "death drops",
                "death ground",
                "merge locked",
                "merge control",
                "hopper locked",
                "hopper control",
                "stranger",
                "owner");
    }

    static FixtureScript mergeLarger() {
        return script(
                walk(
                        drive("merge-larger")
                                .plugin(TestEnvironment.griefPreventionPlugin())
                                .file("plugins/GriefPreventionData/config.yml", LOCK_DROPS)),
                "merge larger",
                "merge larger detail");
    }

    static FixtureScript edit() {
        return script(
                walk(drive("edit").plugin(TestEnvironment.griefPreventionPlugin())),
                "edit player drops",
                "edit player ground",
                "edit cow drops",
                "edit cow ground");
    }

    static FixtureScript spawns() {
        return script(walk(drive("spawn")), "cancel", "travel", "despawn");
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                // What the operator bot hears (the game's echo of the harness's console commands,
                // GriefPrevention's notices, the death message) arrives in no fixed order, and on
                // Eris the death message precedes the plugin's event (ADR-044).
                .filter(text -> !text.startsWith("heard by ErisBot: "))
                .toList();
    }

    private static void requireSame(Result result) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
    }

    /** Both servers show each of these rows: equal rows alone would also pass if nothing ran. */
    private static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }

    @Test
    void griefPreventionLocksTheDropsOfADeathAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(lock());

        requireSame(result);
        requireLocked(rows(result.reference()), "Paper");
        requireLocked(rows(result.eris()), "Eris");
    }

    /**
     * The same with GriefPrevention granted Minecraft access, which turns the CraftBukkit facade on
     * (its own item entity class). Eris only: the grant does not exist on Paper.
     */
    @Test
    void theLockHoldsThroughTheCraftBukkitFacadeToo() throws Exception {
        FixtureScript granted =
                lock(
                        drive("lock")
                                .prepare((target, directory) ->
                                        ErisTomlFixture.grantNms(directory, "GriefPrevention")));

        DifferentialRun.Observed eris = DifferentialRun.run(granted, DifferentialRun.Target.ERIS);

        requireLocked(rows(eris), "Eris with the facade");
    }

    private static void requireLocked(List<String> rows, String where) {
        String drops = "DIAMOND_SWORDx1 DIAMONDx5 GOLD_INGOTx3 IRON_INGOTx16 OAK_LOGx7 STONEx64";
        String locked =
                "DIAMOND_SWORDx1(bot) DIAMONDx5(bot) GOLD_INGOTx3(bot) IRON_INGOTx16(bot)"
                        + " OAK_LOGx7(bot) STONEx64(bot)";
        String merged = locked.replace("DIAMONDx5(bot)", "DIAMONDx8(bot)");
        for (String text :
                List.of(
                        "death drops: " + drops,
                        "death ground: [" + locked + "]",
                        "merge locked: [" + merged + "]",
                        "merge control: [DIAMONDx25(none)]",
                        "hopper locked: took=[] left=[" + merged + "]",
                        "hopper control: took=[EMERALDx9] left=[]",
                        "stranger: has=[] ground=[" + merged + "]",
                        "owner: has=[" + drops.replace("DIAMONDx5", "DIAMONDx8") + "] ground=[]")) {
            assertThat(rows).as("%s on %s", text, where).anyMatch(row -> row.contains(text));
        }
    }

    /**
     * Known difference of the game, not of the plugin layer: Paper's {@code ItemEntity#tryToMerge}
     * lets the item that searches absorb the other whatever the sizes. When the free stack
     * searches, GriefPrevention refuses; when the locked one does, it absorbs the free one.
     * NeoForge keeps the vanilla rule, the larger stack absorbs, so the locked one is always the
     * one that would disappear: both stay. On both servers no diamond is lost and the locked ones
     * stay locked.
     */
    @Test
    void aLargerFreeStackNeverTakesALockedOne() throws Exception {
        Result result = DifferentialRun.both(mergeLarger());

        assertThat(result.reference().observations())
                .extracting(DifferentialRun.Observation::text)
                .anyMatch(row -> row.contains("merge larger detail: [DIAMONDx25(bot)]"));
        assertThat(result.eris().observations())
                .extracting(DifferentialRun.Observation::text)
                .anyMatch(row ->
                        row.contains(
                                "merge larger detail: [DIAMONDx20(none)" + " DIAMONDx5(bot)]"));
        requireOnBoth(result, "merge larger: diamonds=25 lockKept=true");
        assertThat(comparable(result.eris()))
                .containsExactlyElementsOf(comparable(result.reference()));
    }

    private static List<String> comparable(DifferentialRun.Observed side) {
        return rows(side).stream().filter(row -> !row.contains("merge larger detail")).toList();
    }

    @Test
    void anEditedDropListFallsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(edit());

        requireSame(result);
        requireOnBoth(
                result,
                "edit player drops: DIAMONDx3 GOLD_INGOTx3 TORCHx3",
                "edit cow drops: CARVED_PUMPKINx1 EMERALDx2 TORCHx3");
    }

    @Test
    void cancelledTravellingAndOldItemsBehaveAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(spawns());

        requireSame(result);
        requireOnBoth(
                result,
                "cancel: [STRINGx3(none)]",
                "travel: spawn events=[] nether=[cow, item]",
                "despawn: events=[EMERALD, FEATHER] ground=[EMERALDx1(none)]");
    }

    /**
     * Eris only, Paper keeps the inventory by design. The item-loss rule: a plugin that keeps the
     * inventory and takes the items out of the drops gets neither, and every item is on the ground
     * once.
     */
    private static void requireEveryItemDropsOnce(FixtureScript script) throws Exception {
        DifferentialRun.Observed eris = DifferentialRun.run(script, DifferentialRun.Target.ERIS);

        assertThat(rows(eris))
                .anyMatch(row -> row.contains(WARNING))
                .anyMatch(row ->
                        row.contains(
                                "keep: ground=[DIAMONDx5(none) IRON_INGOTx16(none)"
                                        + " OAK_LOGx7(none)] has=[]"));
    }

    @Test
    void essentialsKeepInventoryLosesAndCopiesNothing() throws Exception {
        requireEveryItemDropsOnce(
                script(
                        walk(drive("keep-essentials").plugin(TestEnvironment.essentialsPlugin()))
                                .awaitConsole("warning", ".*" + WARNING + ".*"),
                        "keep"));
    }

    @Test
    void aPluginThatKeepsAndClearsLosesAndCopiesNothing() throws Exception {
        requireEveryItemDropsOnce(
                script(
                        walk(drive("keep-fixture")).awaitConsole("warning", ".*" + WARNING + ".*"),
                        "keep"));
    }
}
