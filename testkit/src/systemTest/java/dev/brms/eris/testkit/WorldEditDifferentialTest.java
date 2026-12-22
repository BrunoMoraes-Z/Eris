// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M4 acceptance of WorldEdit 7.3.9 (roadmap, F5 target list), used as a black box. On Paper 1.21.1
 * WorldEdit loads its fast Paperweight adapter; on Eris there is no CraftBukkit and it falls back
 * to the generic Bukkit-API path, which refuses to edit unless the server admin sets {@code
 * allow-editing-on-unsupported-versions} (WorldEdit {@code BukkitConfiguration}). The script seeds
 * that opt-in on both servers, so the generic path is what Eris runs and Paper ignores the flag.
 */
class WorldEditDifferentialTest {

    /** The opt-in WorldEdit asks for before it edits without an adapter. */
    static final String OPT_IN =
            "allow-editing-on-unsupported-versions: \"I accept that I will receive no support with"
                    + " this flag enabled.\"\n";

    static final FixtureScript ENABLE =
            FixtureScript.named("worldedit-enable")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .file("plugins/WorldEdit/config.yml", OPT_IN)
                    .awaitConsole("worldedit enabled", ".*Enabling WorldEdit.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void worldEditEnablesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * The scripted editing run: {@code //pos1}, {@code //pos2}, {@code //size}, {@code //set},
     * {@code //count}, {@code //undo}, {@code //redo}, {@code //copy}, {@code //paste}, {@code
     * //replace}, a block with properties, {@code //distr} and {@code //schem save}, run as the bot
     * by the {@code wedrive} fixture over empty air. Every line carries what WorldEdit told the
     * player and the block states the two regions hold afterwards.
     */
    static final FixtureScript EDIT =
            FixtureScript.named("worldedit-edit")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.wedrivePlugin())
                    .file("plugins/WorldEdit/config.yml", OPT_IN)
                    .file("plugins/WeDrive/mode", "common")
                    .awaitConsole("worldedit enabled", ".*Enabling WorldEdit.*")
                    .joinAndStay(
                            "ErisBot",
                            java.time.Duration.ofMinutes(4),
                            "we: welcome",
                            "we: scenario done")
                    .awaitConsole("drive enabled", "we: enabled.*")
                    .awaitConsole("ready", "we: ready op=.*")
                    .awaitConsole("stand one", "we: stand at=.*")
                    .awaitConsole("pos1", "we: pos1 ran=.*")
                    .awaitConsole("pos2", "we: pos2 ran=.*")
                    .awaitConsole("size", "we: size ran=.*")
                    .awaitConsole("set stone", "we: set stone ran=.*")
                    .awaitConsole("count stone", "we: count stone ran=.*")
                    .awaitConsole("undo", "we: undo ran=.*")
                    .awaitConsole("redo", "we: redo ran=.*")
                    .awaitConsole("copy", "we: copy ran=.*")
                    .awaitConsole("paste", "we: paste ran=.*")
                    .awaitConsole("replace", "we: replace ran=.*")
                    .awaitConsole("set stairs", "we: set stairs ran=.*")
                    .awaitConsole("distr", "we: distr ran=.*")
                    .awaitConsole("undo replace", "we: undo replace ran=.*")
                    .stop()
                    .build();

    @Test
    void worldEditEditsTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(EDIT);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * What WorldEdit can only do with its version adapter: a block with properties and the
     * schematic format. The two servers are expected to differ, and the test pins how: Paper (fast
     * adapter) sets the stairs with their properties and writes a version 3 schematic whose palette
     * and dimensions are read back; Eris (no adapter) says the property is unknown, refuses {@code
     * //schem save}, writes nothing, and tells the operator once that it runs without an adapter. A
     * change on either side, or any other difference, fails the test.
     */
    static final FixtureScript ADAPTER_DEPENDENT =
            FixtureScript.named("worldedit-adapter-dependent")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.wedrivePlugin())
                    .file("plugins/WorldEdit/config.yml", OPT_IN)
                    .file("plugins/WeDrive/mode", "adapter")
                    .awaitConsole("worldedit enabled", ".*Enabling WorldEdit.*")
                    .joinAndStay(
                            "ErisBot",
                            java.time.Duration.ofMinutes(4),
                            "we: welcome",
                            "we: scenario done")
                    .awaitConsole("paste", "we: paste ran=.*")
                    .awaitConsole("set stairs properties", "we: set stairs properties ran=.*")
                    .awaitConsole("schem save", "we: schem save ran=.*")
                    .awaitConsole("schematic", "we: schematic .*")
                    .awaitConsole("notices", "we: notices=.*")
                    .stop()
                    .build();

    @Test
    void theAdapterDependentStepsDifferExactlyAsDocumented() throws Exception {
        Result result = DifferentialRun.both(ADAPTER_DEPENDENT);
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        System.out.println(result.markdown());

        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());
        List<String> paper = lines(result.reference());
        List<String> eris = lines(result.eris());
        // Paper: the fast adapter reads and writes block properties and schematics.
        require(paper, "set stairs properties", "Operation completed (75 blocks affected).");
        require(
                paper,
                "set stairs properties",
                "A={minecraft:oak_stairs[facing=east,half=top,shape=straight,waterlogged=false]=75}");
        require(paper, "schem save", "wedrive saved.");
        require(
                paper,
                "schematic",
                "version=3 dimensions=5x3x5 offset=[-20, 0, -20] palette={minecraft:stone=75}");
        require(paper, "notices", "notices=0");
        // Eris: the generic path has no properties and no data version, so no schematics.
        require(
                eris,
                "set stairs properties",
                "Unknown property 'facing' for block 'minecraft:oak_stairs'");
        require(eris, "set stairs properties", "A={minecraft:stone=75}");
        require(eris, "schem save", "does not support your Minecraft version");
        require(eris, "schematic", "schematic file=absent");
        require(eris, "notices", "notices=1");
        // Everything else, the paste included, is the same on both.
        java.util.regex.Pattern label =
                java.util.regex.Pattern.compile(
                        "Paper 'console: we: (.+?)( ran=|=| file=| version=)");
        List<String> differing = new java.util.ArrayList<>();
        for (String difference : result.differences()) {
            java.util.regex.Matcher matcher = label.matcher(difference);
            differing.add(matcher.find() ? matcher.group(1) : difference);
        }
        org.junit.jupiter.api.Assertions.assertEquals(
                List.of("set stairs properties", "schem save", "schematic", "notices"), differing);
    }

    private static List<String> lines(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    private static void require(List<String> lines, String step, String text) {
        org.junit.jupiter.api.Assertions.assertTrue(
                lines.stream()
                        .anyMatch(line -> line.contains("we: " + step) && line.contains(text)),
                "expected '" + step + "' to contain '" + text + "' in " + lines);
    }
}
