// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * GriefPrevention 16.18.5 reads the persistent data of hoglins, pandas and polar bears in its
 * damage handler. A binding without entity persistent data throws there, and ten failures in the
 * window disable the plugin, which leaves every claim unprotected. No player or claim is needed:
 * the handler asks before it looks at either.
 *
 * <p>Both rows fail on Eris until entity persistent data exists.
 */
class EntityDataProtectionDifferentialTest {

    private static final int EACH = 4;

    /** {@code /damage} on twelve animals: more failures than the boundary tolerates. */
    @Test
    void damageToSemiHostileAnimalsKeepsGriefPreventionEnabled() throws Exception {
        FixtureScript.Builder script = base("entity-data-damage");
        for (String type : new String[] {"panda", "polar_bear", "hoglin"}) {
            for (int i = 0; i < EACH; i++) {
                script.console(
                        "summon minecraft:" + type + " " + i + " 200 0 " + nbt("hit"),
                        "Summoned new .*");
            }
        }
        script.console("execute as @e[tag=hit] run damage @s 1", "Applied 1\\.0 damage to ");
        verify(script.stop().build());
    }

    /** The same without any command or player doing the damage: animals standing in lava. */
    @Test
    void lavaUnderSemiHostileAnimalsKeepsGriefPreventionEnabled() throws Exception {
        FixtureScript.Builder script =
                base("entity-data-lava")
                        .console("setblock 8 199 8 minecraft:stone", "Changed the block.*")
                        .console("setblock 8 200 8 minecraft:lava", "Changed the block.*");
        for (int i = 0; i < 3 * EACH; i++) {
            script.console("summon minecraft:panda 8.5 200 8.5 " + nbt("burn"), "Summoned new .*");
        }
        script.consoleUntil(
                "data get entity @e[tag=burn,limit=1] Health",
                "has the following entity data: (?!20\\.0f)|No entity was found",
                "data: 20\\.0f");
        verify(script.stop().build());
    }

    private static FixtureScript.Builder base(String name) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.griefPreventionPlugin())
                .awaitConsole("griefprevention enabled", ".*\\[GriefPrevention\\] Boot finished.*")
                .console("forceload add 0 0 15 15", "force loaded")
                // Until entities of the chunk are loaded, selectors do not see a summoned one.
                .console("summon minecraft:marker 0 200 0 {Tags:[\"ready\"]}", "Summoned new .*")
                .consoleUntil("execute if entity @e[tag=ready]", "Test passed.*", "Test failed");
    }

    private static String nbt(String tag) {
        return "{NoAI:1b,NoGravity:1b,IsImmuneToZombification:1b,PersistenceRequired:1b,"
                + "Tags:[\""
                + tag
                + "\"]}";
    }

    private static void verify(FixtureScript script) throws Exception {
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(script.name()))
                .as("no handler failure and no disabled plugin on Eris")
                .isEmpty();
    }
}
