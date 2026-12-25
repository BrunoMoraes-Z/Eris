// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-019: what a plugin writes on entities in a spawn event, a death event, a quit event, {@code
 * onDisable} and from another thread while stopping is there after a restart, as on Paper.
 */
class EntityDataRestartDifferentialTest {

    @Test
    void entityDataSurvivesARestartAsOnPaper() throws Exception {
        FixtureScript script =
                FixtureScript.named("entity-data-restart")
                        .plugin(TestEnvironment.entityDataPlugin())
                        .awaitConsole("enabled", ".*entitydata: enabled.*")
                        .console("forceload add 0 0 15 15", "force loaded")
                        // Allays never spawn by themselves, so the one summoned is the only one.
                        // Until entities of the chunk are loaded, selectors do not see them.
                        .console(
                                "summon minecraft:marker 0 200 0 {Tags:[\"ready\"]}",
                                "Summoned new .*")
                        .consoleUntil(
                                "execute if entity @e[tag=ready]", "Test passed.*", "Test failed")
                        .console(
                                "summon minecraft:allay 1 200 1 "
                                        + "{NoAI:1b,NoGravity:1b,PersistenceRequired:1b}",
                                "Summoned new Allay")
                        .console("edread before", "entitydata: allay before = .*spawn=yes.*")
                        // A first visit that ends while the server runs, for the quit event.
                        .join("ErisBot", "entitydata: welcome")
                        .awaitConsole("left", "ErisBot left the game")
                        .hold("ErisBot")
                        .awaitConsole("back", "entitydata: join = \\{quit=yes\\}")
                        .console("kill ErisBot", "entitydata: death = .*")
                        .restart()
                        .consoleUntil(
                                "execute if entity @e[type=allay]", "Test passed.*", "Test failed")
                        .console("edread after", "entitydata: allay after = .*spawn=yes.*")
                        .hold("ErisBot")
                        .consoleUntil(
                                "edread again",
                                "entitydata: player again = .*death=yes, quit=yes.*",
                                "entitydata: allay again = .*")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
