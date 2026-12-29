// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WorldEdit 7.3.9 with its {@code v1_21} Paperweight adapter (ADR-059), used as a black box, on
 * Paper 1.21.1 and on Eris. Eris grants it Minecraft access from the compatibility database, with
 * no admin list and no WorldEdit option, and every scenario but {@code move} must report the same
 * on both servers.
 */
class WorldEditDifferentialTest {

    /**
     * The opt-in WorldEdit asks for before it edits without an adapter. WorldEdit ignores it once
     * an adapter is loaded; other scripts still seed it.
     */
    static final String OPT_IN =
            "allow-editing-on-unsupported-versions: \"I accept that I will receive no support with"
                    + " this flag enabled.\"\n";

    static final String ADAPTER_LINE =
            "com\\.sk89q\\.worldedit\\.bukkit\\.adapter\\.impl\\.v1_21\\.PaperweightAdapter as the"
                    + " Bukkit adapter";

    /** Every report of the wedrive fixture; the lines that only pace the scenario are left out. */
    private static final String REPORTS =
            "^we: (?!welcome|scenario done)|has the following entity data";

    static final FixtureScript ENABLE =
            FixtureScript.named("worldedit-enable")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .awaitConsole("adapter", ADAPTER_LINE)
                    .join("ErisBot")
                    .stop()
                    .build();

    private static FixtureScript scenario(String mode) {
        return FixtureScript.named("worldedit-" + mode)
                .plugin(TestEnvironment.worldEditPlugin())
                .plugin(TestEnvironment.wedrivePlugin())
                .file("plugins/WeDrive/mode", mode)
                .awaitConsole("adapter", ADAPTER_LINE)
                .joinAndStay(
                        "ErisBot",
                        java.time.Duration.ofMinutes(4),
                        "we: welcome",
                        "we: scenario done")
                .collectConsole(REPORTS)
                .stop()
                .build();
    }

    @Test
    void worldEditEnablesWithItsAdapter() throws Exception {
        Result result = run(ENABLE);

        require(result, "adapter", "PaperweightAdapter");
    }

    /**
     * {@code //set}, {@code //undo}, {@code //redo}, {@code //copy}, {@code //paste} and others.
     */
    @Test
    void worldEditEditsTheSameOnPaperAndOnEris() throws Exception {
        Result result = run(scenario("common"));

        require(result, "count stone", "75");
        require(result, "notices", "notices=0");
    }

    /** What needs the adapter: block properties and the schematic format. */
    @Test
    void theAdapterOnlyStepsAreTheSame() throws Exception {
        Result result = run(scenario("adapter"));

        require(result, "set stairs properties", "Operation completed (75 blocks affected).");
        require(
                result,
                "set stairs properties",
                "A={minecraft:oak_stairs[facing=east,half=top,shape=straight,waterlogged=false]=75}");
        require(result, "schem save", "wedrive saved.");
        require(
                result,
                "schematic",
                "version=3 dimensions=5x3x5 offset=[-20, 0, -20] palette={minecraft:stone=75}");
        require(result, "notices", "notices=0");
    }

    /** A sign, a filled chest, an armor stand, a biome, a tag pattern and a feature. */
    @Test
    void blockEntitiesEntitiesBiomesAndFeaturesAreTheSame() throws Exception {
        Result result = run(scenario("prototype"));

        require(result, "after paste", "items={DIAMOND=5}");
        require(result, "after paste", "text=hello");
        require(result, "after paste entities", "ARMOR_STAND");
        require(result, "source after undo set", "items={DIAMOND=5}");
        require(result, "source after undo replace", "items={DIAMOND=5}");
        require(result, "biome", "minecraft:desert");
        require(result, "tree", "tree=true");
    }

    /**
     * A pasted chest minecart is still removed by {@code //undo} after a garbage collection, and by
     * a second one after {@code //redo} (ADR-059 decision 8).
     */
    @Test
    void aPastedChestMinecartIsUndoneAfterAGarbageCollection() throws Exception {
        Result result = run(scenario("cart"));

        require(result, "collected", "collected=true");
        require(result, "after paste entities", "CHEST_MINECART");
        require(result, "has the following entity data", "minecraft:diamond");
        require(result, "after undo", "entities=[]");
        require(result, "after redo entities", "CHEST_MINECART");
        require(result, "after second undo", "entities=[]");
        require(result, "source entities", "CHEST_MINECART");
    }

    /**
     * {@code //move -e} into chunks that are not loaded loses nothing on either server. Two things
     * differ, both a duplication that Paper has and Eris does not: after the {@code //undo} of a
     * move whose target was never loaded otherwise, Paper leaves the moved armor stand and cow at
     * the target as well as restoring them at the source; and Paper has rail items lying around
     * that Eris does not (the rail block is where it belongs on both).
     */
    @Test
    void moveWithEntitiesIntoUnloadedChunks() throws Exception {
        FixtureScript script = scenario("move");
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());

        // Paper's extra rail items, its late emerald drops and the number of blocks it reports as
        // moved come and go between runs, so they are left out of the comparison. The total Eris
        // drops is still pinned below.
        List<String> paper = stableMoveLines(result.reference());
        List<String> eris = stableMoveLines(result.eris());
        org.junit.jupiter.api.Assertions.assertEquals(paper.size(), eris.size());
        for (int i = 0; i < paper.size(); i++) {
            if (!paper.get(i).contains("we: far target after undo entities=")) {
                org.junit.jupiter.api.Assertions.assertEquals(paper.get(i), eris.get(i));
            }
        }
        require(result, "end dropped=", "{EMERALD=12}");
        require(
                lines(result.reference()),
                "far target after undo entities",
                "[ARMOR_STAND@3/0/3 name=stand, COW@1/0/3 name=cow]");
        require(result, "far target after undo entities", "entities=[]");
        require(result, "target loaded before move", "=false");
        require(result, "target loaded after release", "=false");
        for (String target : List.of("target after move", "target after reload", "kept target")) {
            require(result, target + " entities", "CHEST_MINECART");
            require(result, target + " entities", "ARMOR_STAND");
            require(result, target + " entities", "COW");
            require(result, target + " blocks", "items={DIAMOND=5}");
        }
        require(result, "source after far undo entities", "ARMOR_STAND");
        assertThat(QuietLog.ofErisRun(script.name())).as("quiet Eris log").isEmpty();
    }

    /** {@code WorldInitEvent} and {@code Server#getTags} (ADR-059 decisions 2 and 3). */
    @Test
    void worldInitEventAndTagsAreTheSame() throws Exception {
        FixtureScript script = scenario("worldsetup");
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());

        // NeoForge adds tags of its own namespaces (c:, neoforge:), which Paper does not have.
        List<String> paper = comparable(result.reference());
        List<String> eris = comparable(result.eris());
        org.junit.jupiter.api.Assertions.assertEquals(paper, eris);
        require(eris, "events world", "[init, load]");
        require(eris, "tag blocks logs", "oak_log");
        require(eris, "tag items logs", "oak_log");
        assertThat(QuietLog.ofErisRun(script.name())).as("quiet Eris log").isEmpty();
    }

    /**
     * {@code //regen} with and without a seed in the three dimensions, and its {@code //undo}
     * (ADR-059 track F). The fixture runs every command four times on each server, twice with a
     * selection one chunk larger, and writes {@code ?} where the runs differ, because features that
     * cross chunk borders can depend on the generation order; those positions are not compared, and
     * their number is printed.
     */
    @Test
    void regenIsTheSameInThreeDimensions() throws Exception {
        java.util.Map<DifferentialRun.Target, java.nio.file.Path> servers =
                new java.util.EnumMap<>(DifferentialRun.Target.class);
        FixtureScript script =
                FixtureScript.named("worldedit-regen")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.wedrivePlugin())
                        .file("plugins/WeDrive/mode", "regen")
                        .prepare((target, directory) -> servers.put(target, directory))
                        .awaitConsole("adapter", ADAPTER_LINE)
                        .joinAndStay(
                                "ErisBot",
                                java.time.Duration.ofMinutes(10),
                                "we: welcome",
                                "we: scenario done")
                        .collectConsole(REPORTS)
                        .stop()
                        .build();

        Result result = run(script);

        require(result, "undo differences=", "undo differences=0");
        require(result, "seed changes positions=", "seed changes positions=true");
        require(result, "left as glass=", "left as glass=0");
        for (String line : lines(result.eris())) {
            if (line.contains("undo differences=")) {
                assertThat(line).endsWith("undo differences=0");
            } else if (line.contains("command /regen")) {
                assertThat(line).contains("ran=true").doesNotContainIgnoringCase("fail");
            }
        }
        for (String dimension : List.of("normal", "nether", "the_end")) {
            for (String seed : List.of("world", "seeded")) {
                String file = "plugins/WeDrive/regen-" + dimension + "-" + seed + ".txt";
                List<String> paper =
                        java.nio.file.Files.readAllLines(
                                servers.get(DifferentialRun.Target.PAPER).resolve(file));
                List<String> eris =
                        java.nio.file.Files.readAllLines(
                                servers.get(DifferentialRun.Target.ERIS).resolve(file));
                assertThat(eris).hasSameSizeAs(paper).isNotEmpty();
                int unstable = 0;
                int different = 0;
                int blobOrder = 0;
                String example = "";
                for (int i = 0; i < paper.size(); i++) {
                    if (paper.get(i).equals("?") || eris.get(i).equals("?")) {
                        unstable++;
                    } else if (dimension.equals("nether")
                            && NETHER_BLOBS.contains(paper.get(i))
                            && NETHER_BLOBS.contains(eris.get(i))
                            && !paper.get(i).equals(eris.get(i))) {
                        blobOrder++;
                    } else if (!paper.get(i).equals(eris.get(i))) {
                        different++;
                        example = i + ": Paper " + paper.get(i) + " Eris " + eris.get(i);
                    }
                }
                System.out.println(
                        "regen "
                                + dimension
                                + " "
                                + seed
                                + ": positions="
                                + paper.size()
                                + " not compared="
                                + unstable
                                + " different="
                                + different
                                + " blob order="
                                + blobOrder
                                + " air="
                                + paper.stream().filter("minecraft:air"::equals).count()
                                + " "
                                + example);
                assertThat(different).as(dimension + " " + seed + " " + example).isZero();
                assertThat(unstable).as(dimension + " " + seed).isLessThan(paper.size() / 20);
                assertThat(blobOrder).as(dimension + " " + seed).isLessThanOrEqualTo(64);
            }
        }
    }

    /**
     * Three ore blobs of the nether that each replace netherrack only, so where two of them meet
     * the first to be placed wins. Within a chunk the order is the biome's; across chunks it is the
     * order the chunks are decorated in, which can differ between the two servers, and repeated
     * runs on one server do not always show it. A position that holds one of them on one server and
     * another on the other is counted apart.
     */
    private static final Set<String> NETHER_BLOBS =
            Set.of("minecraft:magma_block", "minecraft:gravel", "minecraft:blackstone");

    private static List<String> withoutRails(DifferentialRun.Observed side) {
        return lines(side).stream().map(line -> line.replaceAll(", RAIL=\\d+", "")).toList();
    }

    private static List<String> stableMoveLines(DifferentialRun.Observed side) {
        return withoutRails(side).stream()
                .map(line ->
                        line.contains("dropped=")
                                ? line.replaceAll("(, )?EMERALD=\\d+", "")
                                : line.replaceAll("\\d+ blocks (?=moved)", "N blocks "))
                .toList();
    }

    private static List<String> comparable(DifferentialRun.Observed side) {
        return lines(side).stream().filter(line -> !line.contains("other namespaces=")).toList();
    }

    private static Result run(FixtureScript script) throws Exception {
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        return result;
    }

    private static List<String> lines(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    /** Both sides are equal by now: that the scenario did what it says is checked on Eris. */
    private static void require(Result result, String step, String text) {
        require(lines(result.eris()), step, text);
    }

    private static void require(List<String> lines, String step, String text) {
        org.junit.jupiter.api.Assertions.assertTrue(
                lines.stream().anyMatch(line -> line.contains(step) && line.contains(text)),
                "expected '" + step + "' to contain '" + text + "' in " + lines);
    }
}
