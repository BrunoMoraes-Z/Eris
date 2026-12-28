// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The entity members WorldGuard 7.0.12 reads in events the game fires: the potion of an arrow that
 * hurts, the drop flag of a falling block whose landing a region refuses, and the saddle of a
 * clicked pig. A member that throws would count against WorldGuard until it is disabled (ADR-041).
 */
class FiredEventGettersDifferentialTest {

    private static final String REGIONS =
            """
            regions:
                guarded:
                    min: {x: 100, y: 200, z: 100}
                    max: {x: 120, y: 206, z: 120}
                    members: {}
                    flags: {ride: deny}
                    owners: {}
                    type: cuboid
                    priority: 0
            """;

    private static final String WORLDGUARD_CONFIG =
            """
            gameplay:
              block-potions:
              - minecraft:slowness
            """;

    private static final int SHOTS = 14;

    private static final List<String> STEPS =
            List.of(
                    "sand falls outside",
                    "sand refused inside",
                    "sand without drop inside",
                    "plain pig inside",
                    "saddled pig inside",
                    "saddle set inside",
                    "saddled pig outside");

    @Test
    void worldGuardReadsTheEventEntitiesAlikeOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("fired-event-getters")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .plugin(TestEnvironment.getterDrivePlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .file("plugins/WorldGuard/worlds/world/regions.yml", REGIONS)
                        .file("plugins/WorldGuard/config.yml", WORLDGUARD_CONFIG)
                        .awaitConsole("drive enabled", "gd: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (int shot = 0; shot < SHOTS; shot++) {
            script.awaitConsole("shot " + shot, "gd: shot " + shot + " .*");
        }
        script.awaitConsole("player shot", "gd: player shot: .*")
                .awaitConsole("skeleton shot", "gd: skeleton shot: .*")
                .awaitConsole("arrow edit none", "gd: arrow edit: none .*")
                .awaitConsole("arrow edit added", "gd: arrow edit: added=.*")
                .awaitConsole("arrow edit changed", "gd: arrow edit: color=.*")
                .awaitConsole("arrow edit cleared", "gd: arrow edit: cleared .*");
        for (String step : STEPS) {
            script.awaitConsole(step, "gd: " + step + ":.*");
        }

        Result result = DifferentialRun.both(script.stop().build());

        System.out.println(result.markdown());
        result.requireMatch();
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows =
                    side.observations().stream().map(DifferentialRun.Observation::text).toList();
            // The player's own shot, and the shot of the skeleton that targets the player.
            assertThat(rows)
                    .as("on %s", side.target())
                    .filteredOn(row -> row.contains("arrows with SLOW are presently disabled"))
                    .hasSize(2);
            assertThat(rows)
                    .as("on %s", side.target())
                    .anyMatch(row ->
                            row.contains("shot 1 poison: cancelled=false color=")
                                    && row.contains(" type=POISON "))
                    .anyMatch(row -> row.contains("shot 2 slowness: cancelled=true "))
                    .anyMatch(row ->
                            row.contains("sand refused inside: ") && row.contains("items=1 "))
                    .anyMatch(row ->
                            row.contains("sand without drop inside: ") && row.contains("items=0 "));
        }
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }
}
