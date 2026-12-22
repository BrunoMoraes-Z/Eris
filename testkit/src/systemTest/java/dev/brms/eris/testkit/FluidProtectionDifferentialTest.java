// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 T2: the fluid and bucket events against the real WorldGuard 7.0.12 and GriefPrevention
 * 16.18.5 on Paper build 133 and on Eris. The game causes everything: fluid sources are placed with
 * {@code /setblock}, and buckets, block items and the claim shovel are right clicks of the client.
 * No driver calls an event.
 */
class FluidProtectionDifferentialTest {

    /** WorldGuard judges the flow flags only with this on (ADR-039). */
    private static final String HIGH_FREQUENCY = "regions:\n  high-frequency-flags: true\n";

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("fluid-" + scenario)
                .plugin(TestEnvironment.fluidProbePlugin())
                .plugin(TestEnvironment.fluidDrivePlugin())
                .file("plugins/FluidDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "fluid: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(12), "wg: welcome", "wg: scenario done");
    }

    private static final String[] BUCKET_ACTIONS = {
        "pour water",
        "pour lava off hand",
        "fill lava",
        "fill water from a stack off hand",
        "creative pour water",
        "creative fill water",
        "waterlog a slab",
        "empty a waterlogged slab",
        "pour a fish",
        "place powder snow",
        "place powder snow off hand",
        "fill powder snow"
    };

    private static List<String> worldLabels() {
        List<String> labels =
                new ArrayList<>(
                        List.of(
                                "water into",
                                "lava into",
                                "water inside",
                                "lava inside",
                                "water into plain",
                                "lava into plain",
                                "water control",
                                "lava control",
                                "water from above",
                                "lava from above",
                                "water from above control",
                                "lava from above control",
                                "events flows",
                                "events flow forms"));
        for (String area : new String[] {"inside", "outside"}) {
            for (String form : new String[] {"obsidian", "cobblestone", "stone", "basalt"}) {
                labels.add(area + " " + form);
            }
            labels.add("events formed " + area);
        }
        labels.add("border");
        labels.add("events border forms");
        bucketLabels(labels, "stranger", "member", "outside");
        for (String torch : new String[] {"stranger wall torch", "member wall torch"}) {
            labels.add(torch);
            labels.add("events " + torch);
        }
        return labels;
    }

    private static void bucketLabels(List<String> labels, String... areas) {
        for (String area : areas) {
            for (String action : BUCKET_ACTIONS) {
                labels.add(area + " " + action);
                labels.add("events " + area + " " + action);
            }
        }
    }

    private static FixtureScript script(FixtureScript.Builder script, List<String> labels) {
        for (String label : labels) {
            // The probe's lines carry their label without spaces.
            String printed =
                    label.startsWith("events ")
                            ? "events " + label.substring(7).replace(' ', '_')
                            : label;
            script.awaitConsole(label, "fluid: " + printed + ":.*");
        }
        return script.stop().build();
    }

    static FixtureScript worldGuard() {
        return script(
                drive("worldguard")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .file("plugins/WorldGuard/config.yml", HIGH_FREQUENCY),
                worldLabels());
    }

    static FixtureScript griefPrevention() {
        return script(
                drive("griefprevention").plugin(TestEnvironment.griefPreventionPlugin()),
                worldLabels());
    }

    static FixtureScript fields() {
        List<String> labels =
                new ArrayList<>(
                        List.of(
                                "water channel",
                                "lava channel",
                                "cancelled flow",
                                "shaft",
                                "events water flows",
                                "events lava flows",
                                "events shaft flows",
                                "events cancelled flows",
                                "cancelled down flow",
                                "open down flow",
                                "events down flows",
                                "free obsidian",
                                "free cobblestone",
                                "free stone",
                                "free basalt",
                                "events formed",
                                "replaced obsidian",
                                "events replaced form",
                                "refused cobblestone",
                                "events refused form",
                                "wall torch on gold",
                                "wall torch off hand",
                                "wall sign on gold",
                                "wall torch on the floor material"));
        for (String torch :
                new String[] {
                    "wall torch on gold",
                    "wall torch off hand",
                    "wall sign on gold",
                    "wall torch on the floor material"
                }) {
            labels.add("events " + torch);
        }
        labels.add("lily pad");
        labels.add("events lily pad");
        bucketLabels(labels, "free", "cancel");
        return script(drive("fields"), labels);
    }

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                // The game's own echo of the harness's console commands to an operator: whether
                // the bot is one yet when it arrives is a matter of timing.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    /**
     * The platform looks for the block a player placed against among the neighbours by state,
     * starting below, so on a floor of the same block as the pillar it names the floor (a known
     * difference of the {@code BlockPlaceEvent} bridge, ADR-022).
     */
    private static final Known SAME_MATERIAL_AGAINST =
            new Known("against=322,209,235 STONE", "against=321,208,235 STONE");

    /**
     * The platform does not report the placement of a place-on-water item: the game places it in
     * {@code BlockItem#useOn} outside the method NeoForge posts its place event from.
     */
    private static final Known LILY_PAD_NOT_REPORTED =
            new Known(
                    "console: fluid: events lily_pad: free place at=273,209,203 new=lily_pad"
                            + " replaced=AIR against=273,209,203 LILY_PAD item=LILY_PADx1 hand=HAND"
                            + " main=LILY_PADx1 off=- canBuild=true cancelled=false .",
                    "console: fluid: events lily_pad:  .");

    /**
     * Paper carries the refusal of the {@code PlayerInteractEvent} of the clicked block over to the
     * item use that follows it, so WorldGuard's refusal there ends the matter and no bucket event
     * is built. Eris fires {@code PlayerInteractEvent} for the item use as a click on air, which
     * WorldGuard lets pass, and then refuses the bucket event. A known difference of the
     * interaction bridge; the blocks and the inventory end the same.
     */
    private static Known refusedAtTheClickOnPaper(
            String action, String clicked, String bucket, String hand, String main) {
        String row = "console: fluid: events stranger_" + action + ": ";
        return new Known(
                row + " .",
                row
                        + "stranger empty block=273,208,203 clicked="
                        + clicked
                        + " face=UP bucket="
                        + bucket
                        + " item=BUCKETx1 hand="
                        + hand
                        + " main="
                        + main
                        + " cancelled=true .");
    }

    /** A text of a Paper row and what the same row reads on Eris. */
    private record Known(String paper, String eris) {}

    /**
     * Every step happened on both servers and every row is equal, except the {@code known} texts,
     * each of which must be found exactly once.
     */
    private static void requireSame(Result result, Known... known) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = rows(result.reference());
        List<String> eris = new ArrayList<>(rows(result.eris()));
        for (Known difference : known) {
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < eris.size() && i < paper.size(); i++) {
                if (paper.get(i).contains(difference.paper())
                        && eris.get(i).contains(difference.eris())) {
                    found.add(i);
                }
            }
            assertThat(found).as("known difference %s", difference).hasSize(1);
            int row = found.get(0);
            eris.set(row, eris.get(row).replace(difference.eris(), difference.paper()));
        }
        assertThat(eris).containsExactlyElementsOf(paper);
    }

    private static void requireQuiet(Result result) throws java.io.IOException {
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * The Eris log is quiet apart from one known gap of GriefPrevention (docs/PLUGIN-ROADMAP.md):
     * after a claim is made its auto-extend task asks for {@code Chunk#getChunkSnapshot}, which is
     * not implemented. Each of the three claims of the script logs it once, and nothing else may be
     * logged.
     */
    private static void requireQuietButForChunkSnapshots(Result result) throws java.io.IOException {
        List<String> lines =
                QuietLog.output(
                        java.nio.file.Path.of(
                                System.getProperty("eris.test.work"),
                                "servers",
                                "diff-" + result.script().name() + "-eris"));
        List<String> rest = new ArrayList<>();
        int gaps = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("Plugin GriefPrevention threw while handling")
                    && i + 1 < lines.size()
                    && lines.get(i + 1).contains("Chunk#getChunkSnapshot")) {
                gaps++;
                i++;
                while (i + 1 < lines.size() && lines.get(i + 1).matches("\\s+(at |\\.\\.\\.).*")) {
                    i++;
                }
            } else {
                rest.add(lines.get(i));
            }
        }
        assertThat(gaps).as("claims whose auto-extend task failed").isEqualTo(3);
        assertThat(QuietLog.problems(rest)).as("quiet Eris log apart from the known gap").isEmpty();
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

    /** What both plugins refuse a stranger and allow a member and the wilderness. */
    private static final String[] BUCKETS_PROTECTED = {
        "stranger pour water: pit=. above=. main=WATER_BUCKETx1",
        "stranger pour lava off hand: pit=. above=. main=- off=LAVA_BUCKETx1",
        "stranger fill lava: pit=l0 above=. main=BUCKETx1",
        "stranger fill water from a stack off hand: pit=w0 above=. main=- off=BUCKETx16",
        "stranger creative pour water: pit=. above=.",
        "stranger creative fill water: pit=w0 above=.",
        "stranger waterlog a slab: pit=oak_slab[type=bottom,waterlogged=false]",
        "stranger empty a waterlogged slab: pit=oak_slab[type=bottom,waterlogged=true]",
        "stranger pour a fish: pit=. above=. main=COD_BUCKETx1 off=- rest=[] cod=0",
        "stranger place powder snow: pit=. above=. main=POWDER_SNOW_BUCKETx1",
        "stranger place powder snow off hand: pit=. above=. main=- off=POWDER_SNOW_BUCKETx1",
        "stranger wall torch: . main=TORCHx1",
        "member pour water: pit=w0 above=. main=BUCKETx1",
        "member fill water from a stack off hand: pit=. above=. main=WATER_BUCKETx1 off=BUCKETx15",
        "member pour a fish: pit=w0 above=. main=BUCKETx1 off=- rest=[] cod=1",
        "member place powder snow: pit=powder_snow above=. main=BUCKETx1",
        "member wall torch: wall_torch[facing=west]",
        "outside pour water: pit=w0 above=. main=BUCKETx1",
        "outside pour lava off hand: pit=l0 above=. main=- off=BUCKETx1",
        "water control: w0 w1 w2 w3 w4 w5 w6 w7 .",
        "lava control: l0 l2 l4 l6 .",
    };

    @Test
    void worldGuardProtectsFluidsAndBucketsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());

        requireSame(
                result,
                refusedAtTheClickOnPaper(
                        "pour_water", "273,207,203", "WATER_BUCKET", "HAND", "WATER_BUCKETx1"),
                refusedAtTheClickOnPaper(
                        "pour_lava_off_hand", "273,207,203", "LAVA_BUCKET", "OFF_HAND", "-"),
                refusedAtTheClickOnPaper(
                        "creative_pour_water",
                        "273,207,203",
                        "WATER_BUCKET",
                        "HAND",
                        "WATER_BUCKETx1"),
                refusedAtTheClickOnPaper(
                        "waterlog_a_slab",
                        "273,208,203",
                        "WATER_BUCKET",
                        "HAND",
                        "WATER_BUCKETx1"));
        requireQuiet(result);
        requireOnBoth(result, BUCKETS_PROTECTED);
        requireOnBoth(
                result,
                "water into: w0 w1 w2 . . .",
                "lava into: l0 l2 l4 . .",
                "water from above: . w8 w8 w8 w0",
                "walled flow cancelled=true");
    }

    @Test
    void griefPreventionProtectsFluidsAndBucketsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention());

        requireSame(result);
        requireQuietButForChunkSnapshots(result);
        requireOnBoth(result, BUCKETS_PROTECTED);
        requireOnBoth(
                result,
                "water into: w0 w1 . . .",
                "lava into: l0 l2 . . .",
                "water inside: w0 w1 w2 w3 w4 w5 w6 w7 .",
                "walled flow cancelled=true",
                "You don't have an administrator's permission to build here.");
    }

    @Test
    void theFluidEventsCarryTheSameFieldsOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(fields());

        requireSame(result, SAME_MATERIAL_AGAINST, LILY_PAD_NOT_REPORTED);
        requireQuiet(result);
        requireOnBoth(
                result,
                "cancelled flow: w0 . . . .",
                "cancelled down flow: below=. beside=.",
                "open down flow: below=w8 beside=w1",
                "free obsidian: obsidian w0 cobblestone",
                "free stone: stone l0",
                "free basalt: basalt[axis=y] blue_ice",
                "replaced obsidian: glass w0 glass",
                "refused cobblestone: l0 l2 l4 l6 w0 w1",
                "free empty block=273,208,203",
                "cancel fill block=304,208,204",
                "cancel place powder snow: pit=. above=. main=POWDER_SNOW_BUCKETx1");
    }
}
