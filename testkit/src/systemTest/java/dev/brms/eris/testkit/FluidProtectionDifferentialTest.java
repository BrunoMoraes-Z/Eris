// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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

    private static final String[] CAULDRON_ACTIONS = {
        "water on snow",
        "lava on snow",
        "water into cauldron",
        "fill from water",
        "fill from lava",
        "snow into cauldron",
        "fill from snow",
        "snow onto snow"
    };

    /** A pour through the outer side of a cauldron on the claim's edge. */
    private static final String FROM_OUTSIDE = "stranger cauldron snow onto snow from outside";

    private static final String[] ALL_FROM_OUTSIDE = {
        FROM_OUTSIDE,
        "stranger cauldron water on snow from outside",
        "stranger cauldron lava on snow from outside"
    };

    static FixtureScript griefPrevention() {
        List<String> labels = worldLabels();
        for (String area : new String[] {"stranger", "member", "outside"}) {
            for (String action : CAULDRON_ACTIONS) {
                String label = area + " cauldron " + action;
                labels.add(label);
                labels.add("events " + label);
            }
        }
        for (String label : ALL_FROM_OUTSIDE) {
            labels.add(label);
            labels.add("events " + label);
        }
        return script(
                drive("griefprevention").plugin(TestEnvironment.griefPreventionPlugin()), labels);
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

    /** What GriefPrevention tells a player it refuses, as the harness records it. */
    private static final String REFUSED_MESSAGE =
            "heard by ErisBot: You don't have an administrator's permission to build here.";

    /**
     * ADR-071, a deliberate difference from Paper: powder snow at a cauldron raises the bucket
     * events on Eris. A stranger keeps nothing of it, where on Paper the snow is scooped out or
     * poured on in the claim; for a member and in the wilderness only the events differ.
     */
    private static Known[] powderSnowCauldron() {
        List<Known> known = new ArrayList<>();
        known.add(
                new Known(
                        "stranger cauldron fill from snow: pit=cauldron above=."
                                + " main=POWDER_SNOW_BUCKETx1",
                        "stranger cauldron fill from snow: pit=powder_snow_cauldron[level=3]"
                                + " above=. main=BUCKETx1"));
        known.add(
                new Known(
                        "stranger cauldron snow onto snow: pit=powder_snow_cauldron[level=3]"
                                + " above=. main=BUCKETx1",
                        "stranger cauldron snow onto snow: pit=powder_snow_cauldron[level=1]"
                                + " above=. main=POWDER_SNOW_BUCKETx1"));
        known.add(
                new Known(
                        "events stranger_cauldron_fill_from_snow: stranger cauldron to=cauldron"
                                + " reason=BUCKET_FILL afterBucket=false cancelled=false .",
                        "events stranger_cauldron_fill_from_snow: stranger fill block=273,208,203"
                                + " clicked=273,208,203 face=UP bucket=BUCKET"
                                + " item=POWDER_SNOW_BUCKETx1 hand=HAND main=BUCKETx1"
                                + " cancelled=true ."));
        known.add(
                new Known(
                        "events stranger_cauldron_snow_onto_snow: stranger cauldron"
                                + " to=powder_snow_cauldron[level=3] reason=BUCKET_EMPTY"
                                + " afterBucket=false cancelled=false .",
                        "events stranger_cauldron_snow_onto_snow: stranger empty"
                                + " block=273,208,203 clicked=273,208,203 face=SELF"
                                + " bucket=POWDER_SNOW_BUCKET item=BUCKETx1 hand=HAND"
                                + " main=POWDER_SNOW_BUCKETx1 cancelled=true ."));
        known.add(
                new Known(
                        FROM_OUTSIDE + ": pit=powder_snow_cauldron[level=3] above=. main=BUCKETx1",
                        FROM_OUTSIDE
                                + ": pit=powder_snow_cauldron[level=1] above=."
                                + " main=POWDER_SNOW_BUCKETx1"));
        String outsideRow = "events " + FROM_OUTSIDE.replace(' ', '_') + ": ";
        known.add(
                new Known(
                        outsideRow
                                + "stranger cauldron to=powder_snow_cauldron[level=3]"
                                + " reason=BUCKET_EMPTY afterBucket=false cancelled=false .",
                        outsideRow
                                + "stranger empty block=270,208,202 clicked=270,208,202"
                                + " face=SELF bucket=POWDER_SNOW_BUCKET item=BUCKETx1 hand=HAND"
                                + " main=POWDER_SNOW_BUCKETx1 cancelled=true ."));
        for (String fluid : new String[] {"water", "lava"}) {
            String bucket = fluid.toUpperCase(Locale.ROOT) + "_BUCKET";
            // A pour that destroys the snow names no side either. Inside the claim only the
            // event differs.
            for (String area : new String[] {"stranger", "member", "outside"}) {
                String block =
                        switch (area) {
                            case "stranger" -> "273,208,203";
                            case "member" -> "304,208,204";
                            default -> "340,208,204";
                        };
                String start = "events " + area + "_cauldron_" + fluid + "_on_snow: ";
                String paperFirst =
                        area.equals("stranger")
                                ? ""
                                : area
                                        + " cauldron to="
                                        + (fluid.equals("water")
                                                ? "water_cauldron[level=3]"
                                                : "lava_cauldron")
                                        + " reason=BUCKET_EMPTY afterBucket=true cancelled=false ; ";
                String head = area + " empty block=" + block + " clicked=" + block + " face=";
                String tail =
                        " bucket="
                                + bucket
                                + " item=BUCKETx1 hand=HAND main="
                                + bucket
                                + "x1 cancelled="
                                + area.equals("stranger")
                                + " .";
                known.add(
                        new Known(
                                start + paperFirst + head + "UP" + tail,
                                start + paperFirst + head + "SELF" + tail));
            }
            // Through the outer side of the cauldron on the claim's edge Paper lets the pour in.
            String label = "stranger cauldron " + fluid + " on snow from outside";
            String poured = fluid.equals("water") ? "water_cauldron[level=3]" : "lava_cauldron";
            known.add(
                    new Known(
                            label + ": pit=" + poured + " above=. main=BUCKETx1",
                            label
                                    + ": pit=powder_snow_cauldron[level=1] above=. main="
                                    + bucket
                                    + "x1"));
            String row = "events " + label.replace(' ', '_') + ": ";
            String event =
                    "stranger empty block=270,208,202 clicked=270,208,202 face=%s bucket="
                            + bucket
                            + " item=BUCKETx1 hand=HAND main="
                            + bucket
                            + "x1 cancelled=%s .";
            known.add(
                    new Known(
                            row
                                    + "stranger cauldron to="
                                    + poured
                                    + " reason=BUCKET_EMPTY afterBucket=true cancelled=false ; "
                                    + event.formatted("WEST", false),
                            row + event.formatted("SELF", true)));
        }
        for (String area : new String[] {"member", "outside"}) {
            String block = area.equals("member") ? "304,208,204" : "340,208,204";
            String pour =
                    area
                            + " empty block="
                            + block
                            + " clicked="
                            + block
                            + " face=SELF bucket=POWDER_SNOW_BUCKET item=BUCKETx1 hand=HAND"
                            + " main=POWDER_SNOW_BUCKETx1 cancelled=false";
            String fill =
                    area
                            + " fill block="
                            + block
                            + " clicked="
                            + block
                            + " face=UP bucket=BUCKET item=POWDER_SNOW_BUCKETx1 hand=HAND"
                            + " main=BUCKETx1 cancelled=false";
            known.add(allowed(area, "snow_into_cauldron", "BUCKET_EMPTY", pour));
            known.add(allowed(area, "fill_from_snow", "BUCKET_FILL", fill));
            known.add(allowed(area, "snow_onto_snow", "BUCKET_EMPTY", pour));
        }
        return known.toArray(Known[]::new);
    }

    /** An allowed use: the bucket event Paper does not raise, before the level event. */
    private static Known allowed(String area, String action, String reason, String bucketEvent) {
        String row = "events " + area + "_cauldron_" + action + ": " + area + " cauldron to=";
        String to = reason.equals("BUCKET_FILL") ? "cauldron" : "powder_snow_cauldron[level=3]";
        String level = row + to + " reason=" + reason;
        return new Known(
                level + " afterBucket=false cancelled=false .",
                level + " afterBucket=true cancelled=false ; " + bucketEvent + " .");
    }

    /** A text of a Paper row and what the same row reads on Eris. */
    private record Known(String paper, String eris) {}

    /**
     * Every step happened on both servers and every row is equal, except the {@code known} texts,
     * each of which must be found exactly once.
     */
    private static void requireSame(Result result, Known... known) throws java.io.IOException {
        requireSame(result, List.of(), known);
    }

    /** As {@link #requireSame(Result, Known...)}; Eris also has each of {@code erisOnly} once. */
    private static void requireSame(Result result, List<String> erisOnly, Known... known)
            throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = rows(result.reference());
        List<String> eris = new ArrayList<>(rows(result.eris()));
        for (String extra : erisOnly) {
            // The last one: what only Eris has happens at the end, in the cauldron steps.
            int last = eris.lastIndexOf(extra);
            assertThat(last).as("Eris only: %s", extra).isNotNegative();
            eris.remove(last);
        }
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

        // The stranger is told once more than on Paper for each use only Eris refuses: three of
        // powder snow and the water and lava pours from outside.
        requireSame(result, Collections.nCopies(5, REFUSED_MESSAGE), powderSnowCauldron());
        requireQuiet(result);
        requireOnBoth(result, BUCKETS_PROTECTED);
        // The bucket events of a cauldron come before its level event, as far as Paper fires them.
        requireOnBoth(
                result,
                "stranger cauldron water on snow: pit=powder_snow_cauldron[level=3]",
                "stranger cauldron lava on snow: pit=powder_snow_cauldron[level=3]",
                "member cauldron water on snow: pit=water_cauldron[level=3]",
                "outside cauldron fill from water: pit=cauldron",
                "afterBucket=true");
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

        requireSame(result, LILY_PAD_NOT_REPORTED);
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
