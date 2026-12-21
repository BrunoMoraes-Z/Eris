// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-032 Amendment A: the {@code configprobe} fixture does the unguarded reads and the {@code set}
 * and {@code save} calls that LibreLogin, OldCombatMechanics and EliteMobs do, on the pinned Paper
 * reference and on Eris. Every console line must be identical: a plugin that works on Paper must
 * find the same keys, types and defaults on Eris.
 */
class ConfigProbeDifferentialTest {

    static final FixtureScript PROBE =
            FixtureScript.named("configprobe")
                    .plugin(TestEnvironment.configProbePlugin())
                    .awaitConsole(
                            "proxy flags",
                            "configprobe: C01 bungeecord=false velocitySpigot=false velocityPaper=false")
                    .awaitConsole("regen", "configprobe: C02 regen=6\\.0")
                    .awaitConsole("tracking", "configprobe: C03 tracking=128")
                    .awaitConsole("attribute", "configprobe: C04 maxHealth=2048\\.0")
                    .awaitConsole(
                            "save", "configprobe: C05 saved=true maxHealth=4096\\.0 again=4096\\.0")
                    .awaitConsole("shared", "configprobe: C06 sharedInstance=true")
                    .awaitConsole(
                            "bukkit",
                            "configprobe: C07 throttle=4000 verbose=default monsters=70 autosave=6000")
                    .awaitConsole(
                            "paper",
                            "configprobe: C08 defaults=\\w+ worldSection=true noPermission=true")
                    .awaitConsole(
                            "getters",
                            "configprobe: C09 end=true nether=true throttle=4000 shutdown=Server closed update=update warning=DEFAULT idle=0")
                    .awaitConsole(
                            "limits",
                            "configprobe: C10 monster=70 animal=10 waterAnimal=5 ambient=15 axolotl=5 ticksAnimal=400 ticksMonster=1 ticksAxolotl=1")
                    .awaitConsole(
                            "permission message", "configprobe: C11 permissionMessage=&cI'm sorry")
                    .awaitConsole(
                            "aliases",
                            "configprobe: C12 aliases=\\[icanhasbukkit\\] icanhasbukkit=version \\$1-")
                    .awaitConsole(
                            "misc",
                            "configprobe: C13 SpawnCategory\\.MISC does not have a spawn limit")
                    .stop()
                    .build();

    @Test
    void theConfigViewsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(PROBE);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
