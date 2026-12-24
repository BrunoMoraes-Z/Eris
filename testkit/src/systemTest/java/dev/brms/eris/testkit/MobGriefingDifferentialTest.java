// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * ADR-045 M1b: mobs, and a player by falling and walking, change blocks against the real WorldGuard
 * 7.0.12 and GriefPrevention 16.18.5 on Paper build 133 and on Eris. The game causes everything; no
 * driver calls an event. Every act happens in a protected area and in an unprotected control far
 * from it. Compared are end states and the first event of each class and actor, never counts, since
 * mobs are random. A control that did not change fails its row.
 */
class MobGriefingDifferentialTest {

    private static final String[] CASES = {
        "wither",
        "enderman takes",
        "enderman leaves",
        "zombie door",
        "ravager crops",
        "ravager leaves",
        "rabbit",
        "sheep",
        "silverfish",
        "cow farmland",
        "cow eggs",
        "player farmland",
        "player eggs",
        "snow golem",
        "wither rose",
        "frost walker",
        "fox berries",
        "silverfish merge",
        "zombie eggs"
    };

    /** GriefPrevention forbids some of these acts everywhere unless told otherwise. */
    private static final String GP_CONFIG =
            """
            GriefPrevention:
              EndermenMoveBlocks: true
              SilverfishBreakBlocks: true
              CreaturesTrampleCrops: true
              RabbitsEatCrops: true
              HardModeZombiesBreakDoors: true
              Claims:
                RavagersBreakBlocks: true
            """;

    static FixtureScript script(String scenario) {
        FixtureScript.Builder script =
                FixtureScript.named("mob-griefing-" + scenario)
                        .plugin(TestEnvironment.mobGriefDrivePlugin())
                        .file("plugins/MobGriefDrive/scenario.txt", scenario)
                        .awaitConsole("drive enabled", "grief: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(20),
                                "wg: welcome",
                                "wg: scenario done");
        if (scenario.equals("worldguard")) {
            script.plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.worldGuardPlugin())
                    .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN);
        } else {
            script.plugin(TestEnvironment.griefPreventionPlugin())
                    .file("plugins/GriefPreventionData/config.yml", GP_CONFIG);
        }
        for (String area : new String[] {"inside", "outside"}) {
            for (String name : CASES) {
                script.awaitConsole(area + " " + name, "grief: " + area + " " + name + ":.*");
            }
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> text.startsWith("console:") || text.startsWith("stop:"))
                .toList();
    }

    /**
     * @param refusedEverywhere the cases whose act the plugin refuses with or without protection:
     *     the control then proves the question was asked and refused, not that the block moved
     * @param neverAsked the protected pens the plugin never asks about, because it refuses the act
     *     that leads there
     */
    private static void check(
            Result result, Set<String> refusedEverywhere, Set<String> neverAsked) {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        List<String> unmoved = new ArrayList<>();
        List<String> unasked = new ArrayList<>();
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String name : CASES) {
                // Without an event a protected pen that did not change shows nothing.
                if (!neverAsked.contains(name)
                        && rows(side).stream()
                                .noneMatch(text ->
                                        text.contains("inside " + name + ": changed=")
                                                && !text.endsWith("events=[]"))) {
                    unasked.add(side.target() + " " + name);
                }
                boolean refused = refusedEverywhere.contains(name);
                String row = "outside " + name + ": changed=" + !refused;
                // Changed, and asked about: a change by something else proves nothing.
                if (rows(side).stream()
                        .noneMatch(text -> text.contains(row) && !text.endsWith("events=[]"))) {
                    unmoved.add(side.target() + " " + name);
                }
            }
            // The rose's actor is the entity that dies, not the wither.
            assertThat(rows(side))
                    .anyMatch(text ->
                            text.contains("outside wither rose:")
                                    && text.contains("EntityBlockFormEvent PIG "));
        }
        assertThat(unmoved).as("controls that did not change").isEmpty();
        assertThat(unasked).as("protected pens without an event").isEmpty();
    }

    @Test
    void worldGuardJudgesMobsAlikeOnPaperAndOnEris() throws Exception {
        check(DifferentialRun.both(script("worldguard")), Set.of(), Set.of());
    }

    @Test
    void griefPreventionJudgesMobsAlikeOnPaperAndOnEris() throws Exception {
        // GriefPrevention lets no mob turn farmland to dirt, claimed or not.
        check(
                DifferentialRun.both(script("griefprevention")),
                Set.of("cow farmland"),
                Set.of("wither rose"));
    }
}
