// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.file.Files;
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
                    .prepare(ConfigProbeDifferentialTest::overrides)
                    .awaitConsole(
                            "proxy flags",
                            "configprobe: C01 bungeecord=false velocitySpigot=false velocityPaper=false")
                    .awaitConsole("regen", "configprobe: C02 regen=6\\.0")
                    .awaitConsole("tracking", "configprobe: C03 tracking=128")
                    .awaitConsole("attribute", "configprobe: C04 maxHealth=1000\\.0")
                    .awaitConsole(
                            "save", "configprobe: C05 saved=true maxHealth=4096\\.0 again=4096\\.0")
                    .awaitConsole("shared", "configprobe: C06 sharedInstance=true")
                    .awaitConsole(
                            "bukkit",
                            "configprobe: C07 end=false throttle=1234 verbose=default monsters=33 autosave=6000")
                    .awaitConsole(
                            "paper",
                            "configprobe: C08 defaults=\\w+ worldSection=true noPermission=true")
                    .awaitConsole(
                            "getters",
                            "configprobe: C09 end=false nether=false throttle=1234 shutdown=Bye update=update warning=DEFAULT idle=10")
                    .awaitConsole(
                            "limits",
                            "configprobe: C10 monster=33 animal=10 waterAnimal=5 ambient=15 axolotl=5 ticksAnimal=222 ticksMonster=1 ticksAxolotl=1")
                    .awaitConsole(
                            "permission message", "configprobe: C11 permissionMessage=&cI'm sorry")
                    .awaitConsole(
                            "aliases",
                            "configprobe: C12 aliases=\\[icanhasbukkit, vv\\] icanhasbukkit=version \\$1-")
                    .awaitConsole(
                            "reload",
                            "configprobe: C14 reload=true aliases=\\[icanhasbukkit, vv\\] vv=true")
                    .awaitConsole(
                            "misc",
                            "configprobe: C13 SpawnCategory\\.MISC does not have a spawn limit")
                    .stop()
                    .build();

    /**
     * The same non-default values on both servers: Paper's own yml files on the reference, the
     * matching keys of eris.toml on Eris. The alias table lists both aliases because an explicit
     * table replaces the default one.
     */
    static void overrides(DifferentialRun.Target target, java.nio.file.Path dir)
            throws java.io.IOException {
        // The live game values: the same server.properties on both servers.
        patch(dir.resolve("server.properties"), "allow-nether=true", "allow-nether=false");
        patch(dir.resolve("server.properties"), "player-idle-timeout=0", "player-idle-timeout=10");
        if (target == DifferentialRun.Target.ERIS) {
            java.nio.file.Path toml = dir.resolve("eris.toml");
            String existing = Files.exists(toml) ? Files.readString(toml) : "";
            Files.writeString(
                    toml,
                    existing
                            + "\n[bukkit]\nallow-end = false\nconnection-throttle = 1234\n"
                            + "shutdown-message = \"Bye\"\n"
                            + "[bukkit.spawn-limits]\nmonsters = 33\n"
                            + "[bukkit.ticks-per]\nanimal-spawns = 222\n"
                            + "[spigot.attribute]\nmax-health = 1000\n"
                            + "[commands.aliases]\nicanhasbukkit = [\"version $1-\"]\n"
                            + "vv = [\"version\"]\n");
        } else {
            patch(dir.resolve("bukkit.yml"), "allow-end: true", "allow-end: false");
            patch(
                    dir.resolve("bukkit.yml"),
                    "connection-throttle: 4000",
                    "connection-throttle: 1234");
            patch(
                    dir.resolve("bukkit.yml"),
                    "shutdown-message: Server closed",
                    "shutdown-message: Bye");
            patch(dir.resolve("bukkit.yml"), "monsters: 70", "monsters: 33");
            patch(dir.resolve("bukkit.yml"), "animal-spawns: 400", "animal-spawns: 222");
            patch(
                    dir.resolve("spigot.yml"),
                    "maxHealth:\n      max: 2048.0",
                    "maxHealth:\n      max: 1000.0");
            Files.writeString(
                    dir.resolve("commands.yml"),
                    Files.readString(dir.resolve("commands.yml")) + "  vv:\n  - version\n");
        }
    }

    private static void patch(java.nio.file.Path file, String from, String to)
            throws java.io.IOException {
        String text = Files.readString(file).replace("\r\n", "\n");
        assertThat(text).as(file + " holds " + from).contains(from);
        Files.writeString(file, text.replace(from, to));
    }

    @Test
    void theConfigViewsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(PROBE);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();

        // The save round trip on Eris: the plugin's change reached eris.toml in place, the owner's
        // overrides and the comments are still there, and no YAML file was created.
        java.nio.file.Path server =
                TestEnvironment.workRoot().resolve("servers").resolve("diff-configprobe-eris");
        String toml = Files.readString(server.resolve("eris.toml"));
        assertThat(toml)
                .contains("max-health = 4096")
                .doesNotContain("max-health = 1000")
                .contains("connection-throttle = 1234")
                .contains("monsters = 33")
                .contains("[spark]\nenabled = false")
                .doesNotContain("unmapped");
        assertThat(Files.exists(server.resolve("spigot.yml"))).isFalse();
        assertThat(Files.exists(server.resolve("bukkit.yml"))).isFalse();
        assertThat(Files.exists(server.resolve("plugins/ConfigProbe/probe-spigot.yml"))).isFalse();
    }
}
