// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-058 tracks T3 and T4: the answers of the scoreboard API, its exception texts included, on
 * Paper build 133 and on Eris, and a death counted on a private scoreboard. Packets are not
 * compared.
 */
class ScoreboardDifferentialTest {

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("scoreboard-calls")
                        .plugin(TestEnvironment.scoreboardDrivePlugin())
                        .prepare((target, server) -> {
                            // A grant loads the CraftBukkit facade: its CraftPlayer must
                            // forward the scoreboard calls.
                            if (target == DifferentialRun.Target.ERIS) {
                                ErisTomlFixture.grantNms(server, "ScoreboardDrive");
                            }
                        })
                        .awaitConsole("startup", "sb: startup .*")
                        .awaitConsole("world load", "sb: worldload .*")
                        .console("sb calls", "sb: criteria .*");
        for (String label :
                java.util.List.of(
                        "objective",
                        "health",
                        "slots",
                        "scores",
                        "formats",
                        "trigger",
                        "team",
                        "errors",
                        "statistics",
                        "lines",
                        "identity")) {
            script.awaitConsole(label, "sb: " + label + " .*");
        }
        return script.hold("ErisBot")
                .awaitConsole("player", "sb: player .*")
                .console("kill ErisBot", "Killed ErisBot")
                .console("sb deaths", "sb: deaths=.*")
                .stop()
                .build();
    }

    @Test
    void theScoreboardApiAnswersAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(
                        java.nio.file.Files.readString(
                                TestEnvironment.workRoot()
                                        .resolve("servers")
                                        .resolve("diff-" + result.script().name() + "-eris")
                                        .resolve("logs/latest.log")))
                .as("the facade player was in use")
                .contains("craftplayer=CraftPlayer");
        // Equal rows alone would also pass if the calls failed the same way on both.
        assertThat(result.eris().observations())
                .anyMatch(row -> row.text().contains("sb: identity true true true true true"))
                .anyMatch(row -> row.text().contains("sb: deaths=1 main-has=false"));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }
}
