// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-058: a saved scoreboard is all there after a boot with a {@code load: STARTUP} plugin that
 * takes the name of a saved objective as early as it can. Were the main scoreboard offered before
 * the game had read the saved one, the name would be free, the game would drop the saved data and
 * the next save would overwrite the file. The third boot reads that next save.
 */
class ScoreboardRestartDifferentialTest {

    private static final String KEPT = "alice=7 bob=1 keepers=[alice]";

    @Test
    void aSavedScoreboardSurvivesAStartupPlugin() throws Exception {
        FixtureScript script =
                FixtureScript.named("scoreboard-restart")
                        .plugin(TestEnvironment.scoreboardDrivePlugin())
                        .awaitConsole("startup", "sb: startup .*")
                        .console("scoreboard objectives add saved dummy", "Created new objective.*")
                        .console("scoreboard players set alice saved 7", "Set \\[saved\\].*")
                        .console("team add keepers", "Created team.*")
                        .console("team join keepers alice", "Added alice to team.*")
                        .console("sb seed", "sb: seed marked")
                        .restart()
                        .awaitConsole("early register", "sb: early register=.*")
                        .awaitConsole("early", "sb: early alice=.*")
                        // A change, so that the scoreboard is written again.
                        .console("sb touch", "sb: touched .*")
                        .restart()
                        .console("sb check", "sb: check .*")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);

        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(result.eris().observations())
                .anyMatch(row -> row.text().contains("An objective of name 'saved' already exists"))
                .anyMatch(row -> row.text().contains("sb: check " + KEPT));
    }
}
