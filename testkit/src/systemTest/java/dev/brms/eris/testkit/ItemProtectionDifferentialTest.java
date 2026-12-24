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

    private static final String[] GRAVES = {
        "both",
        "probe",
        "full",
        "drops",
        "inventory",
        "rule",
        "toll",
        "empty",
        "emptyread",
        "retype",
        "retyperead",
        "store",
        "twin"
    };

    static FixtureScript graves() {
        return graves(drive("grave"));
    }

    private static FixtureScript graves(FixtureScript.Builder start) {
        List<String> labels = new java.util.ArrayList<>();
        for (String grave : GRAVES) {
            labels.add("grave " + grave + " seen");
            labels.add("grave " + grave);
        }
        labels.add("grave picked");
        return script(walk(start), labels.toArray(String[]::new));
    }

    static FixtureScript spawns() {
        return script(walk(drive("spawn")), "cancel", "travel", "despawn");
    }

    private static final String SIX =
            "[DIAMONDx5 GOLD_INGOTx3 IRON_BOOTSx1 IRON_INGOTx16 OAK_LOGx7 STONEx64]";

    private static final String NO_DIAMONDS =
            "[GOLD_INGOTx3 IRON_BOOTSx1 IRON_INGOTx16 OAK_LOGx7 STONEx64]";

    private static final String RETYPED =
            "[EMERALDx5 GOLD_INGOTx3 IRON_BOOTSx1 IRON_INGOTx16 OAK_LOGx7 STONEx64]";

    /**
     * The exact stacks of each grave: what the listener saw, what it stored (read long after the
     * event), what lies on the ground and what the player has. Store plus ground is what the player
     * carried, each stack once.
     */
    private static void requireGraves(List<String> rows, String where) {
        String seen = "listedInInventory=true drops=" + SIX + " inventory=" + SIX;
        String stored = "store=" + SIX + " ground=[] has=[]";
        for (String text :
                List.of(
                        "grave both seen: " + seen,
                        "grave both: " + stored,
                        "grave probe seen: " + seen,
                        "grave probe: " + stored,
                        "grave full seen: " + seen,
                        "grave full: store=[DIAMONDx5 GOLD_INGOTx3 IRON_INGOTx16 STONEx64]"
                                + " ground=[IRON_BOOTSx1 OAK_LOGx7] has=[]",
                        "grave drops seen: " + seen,
                        "grave drops: " + stored,
                        "grave inventory seen: " + seen,
                        "grave inventory: store=[] ground=" + SIX + " has=[]",
                        "grave rule seen: listedInInventory=true drops=[] inventory=" + SIX,
                        "grave rule: " + stored,
                        "grave toll seen: " + seen,
                        "grave toll: store=[] ground=[DIAMONDx2 GOLD_INGOTx3 IRON_BOOTSx1"
                                + " OAK_LOGx7 STONEx64] has=[]",
                        "grave empty seen: unread",
                        "grave empty: store=[] ground=" + NO_DIAMONDS + " has=[]",
                        "grave emptyread seen: after=" + NO_DIAMONDS,
                        "grave emptyread: store=[] ground=" + NO_DIAMONDS + " has=[]",
                        "grave retype seen: unread",
                        "grave retype: store=[] ground=" + RETYPED + " has=[]",
                        "grave retyperead seen: after=" + RETYPED,
                        "grave retyperead: store=[] ground=" + RETYPED + " has=[]",
                        "grave store seen: " + seen,
                        "grave store: store=" + SIX + " ground=" + SIX + " has=[]",
                        "grave picked: store=" + SIX + " ground=[] has=" + SIX)) {
            assertThat(rows).as("%s on %s", text, where).anyMatch(row -> row.contains(text));
        }
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                // The game's own echo of the harness's console commands to an operator, and the
                // client's answer to the walk command: whether they reach the bot, and when, is
                // a matter of timing.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .filter(text -> !text.contains("itemdone"))
                .filter(text -> !text.startsWith("heard by ErisBot: <command.unknown"))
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

    /**
     * The ways grave plugins take the items (ADR-044 section 4a). The last one differs by design:
     * of two equal stacks with one removed from the drops and one asked to be kept, Paper keeps one
     * in the inventory and drops the listed one; Eris cannot keep, so both fall.
     */
    @Test
    void graveWaysEndTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(graves());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        requireGraves(rows(result.reference()), "Paper");
        requireGraves(rows(result.eris()), "Eris");
        assertThat(rows(result.reference()))
                .anyMatch(
                        row -> row.contains("grave twin: store=[] ground=[STONEx3] has=[STONEx3]"));
        assertThat(rows(result.eris()))
                .anyMatch(row -> row.contains("grave twin: store=[] ground=[STONEx6] has=[]"));
        assertThat(withoutTwin(result.eris()))
                .containsExactlyElementsOf(withoutTwin(result.reference()));
    }

    private static List<String> withoutTwin(DifferentialRun.Observed side) {
        return rows(side).stream().filter(row -> !row.contains("grave twin:")).toList();
    }

    /** The same ways with the CraftBukkit facade on, its stacks and player inventory. Eris only. */
    @Test
    void graveWaysLoseAndCopyNothingThroughTheFacade() throws Exception {
        FixtureScript granted =
                graves(
                        drive("grave")
                                .prepare((target, directory) ->
                                        ErisTomlFixture.grantNms(directory, "ItemDrive")));

        List<String> rows = rows(DifferentialRun.run(granted, DifferentialRun.Target.ERIS));

        requireGraves(rows, "Eris with the facade");
        assertThat(rows)
                .anyMatch(row -> row.contains("grave twin: store=[] ground=[STONEx6] has=[]"));
    }

    /**
     * ADR-049, a known difference: a partial {@code removeItem} or {@code addItem} in a death
     * leaves the changed stack in the slot on Eris, so repeated changes add up in the drop. On
     * Paper only the first one reaches it, which loses or takes items.
     */
    @Test
    void repeatedPartialChangesInADeathAddUpOnEris() throws Exception {
        Result result = DifferentialRun.both(partials());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        requirePartials(rows(result.reference()), "Paper", 3, 3, 7);
        requirePartials(rows(result.eris()), "Eris", 1, 5, 9);
    }

    private static FixtureScript partials() {
        return script(
                walk(drive("partial")), "grave removetwice", "grave removeadd", "grave addtwice");
    }

    private static void requirePartials(
            List<String> rows, String where, int removeTwice, int removeAdd, int addTwice) {
        int[] diamonds = {removeTwice, removeAdd, addTwice};
        String[] ways = {"removetwice", "removeadd", "addtwice"};
        for (int i = 0; i < ways.length; i++) {
            String text =
                    "grave "
                            + ways[i]
                            + ": store=[] ground=[DIAMONDx"
                            + diamonds[i]
                            + " GOLD_INGOTx3 IRON_BOOTSx1 IRON_INGOTx16 OAK_LOGx7 STONEx64] has=[]";
            assertThat(rows).as("%s on %s", text, where).anyMatch(row -> row.contains(text));
        }
    }

    /**
     * ADR-049, Eris only: a chest set to 127 through a view holds what it can save, and the items
     * are there after a restart. A count the game cannot save would empty the chest.
     */
    @Test
    void aChestSetPastItsLimitThroughAViewKeepsItsItemsOverARestart() throws Exception {
        FixtureScript script =
                walk(drive("overfill"))
                        .awaitConsole("overfill set", "item: overfill set:.*")
                        .restart()
                        .console(
                                "data get block 222 209 220 Items",
                                ".*222, 209, 220 has the following block data.*")
                        .stop()
                        .build();

        DifferentialRun.Observed eris = DifferentialRun.run(script, DifferentialRun.Target.ERIS);

        assertThat(rows(eris))
                .anyMatch(row -> row.contains("overfill set: view=64 slot=64"))
                .anyMatch(row ->
                        row.contains("has the following block data")
                                && row.contains("count: 64")
                                && row.contains("minecraft:diamond"));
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
