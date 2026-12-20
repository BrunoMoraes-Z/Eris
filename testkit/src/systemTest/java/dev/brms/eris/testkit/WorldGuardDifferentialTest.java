// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M4 acceptance of WorldGuard 7.0.12 (roadmap, F5 target list) on top of WorldEdit 7.3.9, both used
 * as black boxes. WorldGuard needs no version adapter: it uses only the public Bukkit and Paper API
 * (its Paper-only listeners are registered only when PaperLib says Paper). The scripted run defines
 * two regions with WorldEdit selections, sets flags, drops operator status and drives a non-member
 * through what the flags guard.
 */
class WorldGuardDifferentialTest {

    static final FixtureScript ENABLE =
            FixtureScript.named("worldguard-enable")
                    .plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.worldGuardPlugin())
                    .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                    .awaitConsole("worldedit enabled", ".*Enabling WorldEdit.*")
                    .awaitConsole("worldguard enabled", ".*Enabling WorldGuard.*")
                    // WorldGuard logs through the global JUL logger com.sk89q.worldguard: these
                    // lines reach the server log only when the JUL root is routed to it.
                    .awaitConsole(
                            "world configuration", ".*\\[WorldGuard\\] \\(world\\) TNT ignition.*")
                    .awaitConsole(
                            "world loaded",
                            ".*\\[WorldGuard\\] Loaded configuration for world 'world'.*")
                    .awaitConsole(
                            "region data", ".*\\[WorldGuard\\] Loading region data\\.\\.\\..*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void worldGuardEnablesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());

        result.requireMatch();
    }

    private static FixtureScript.Builder drive(String name) {
        FixtureScript.Builder script =
                FixtureScript.named(name)
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .plugin(TestEnvironment.wgdrivePlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .awaitConsole("worldguard enabled", ".*Enabling WorldGuard.*")
                        .awaitConsole("drive enabled", "wg: enabled")
                        .joinAndStay(
                                "ErisBot",
                                Duration.ofMinutes(6),
                                "wg: welcome",
                                "wg: scenario done");
        for (String[] step : STEPS) {
            script.awaitConsole(step[0], "wg: " + step[1] + ".*");
        }
        return script;
    }

    /** Label and the console prefix of every line the fixture prints, in order. */
    static final String[][] STEPS = {
        {"ready", "ready op="},
        {"stand", "stand at="},
        {"platform", "platform "},
        {"pos1 test", "pos1 test ran="},
        {"pos2 test", "pos2 test ran="},
        {"define test", "define test ran="},
        {"flag build", "flag build ran="},
        {"flag use", "flag use ran="},
        {"flag pvp", "flag pvp ran="},
        {"flag entry", "flag entry ran="},
        {"flag exit", "flag exit ran="},
        {"flag mob-spawning", "flag mob-spawning ran="},
        {"flag chest-access", "flag chest-access ran="},
        {"pos1 hall", "pos1 hall ran="},
        {"pos2 hall", "pos2 hall ran="},
        {"define hall", "define hall ran="},
        {"flag greeting", "flag greeting ran="},
        {"flag farewell", "flag farewell ran="},
        {"info test", "info test ran="},
        {"list", "list ran="},
        {"deopped", "deopped op="},
        {"permissions", "permissions bypass="},
        {"break inside", "break inside cancelled="},
        {"break outside", "break outside cancelled="},
        {"place inside", "place inside cancelled="},
        {"place outside", "place outside cancelled="},
        {"chest inside", "chest inside cancelled="},
        {"chest outside", "chest outside cancelled="},
        {"door inside", "door inside cancelled="},
        {"button inside", "button inside cancelled="},
        {"lever inside", "lever inside cancelled="},
        {"button outside", "button outside cancelled="},
        {"hit player inside", "hit player inside cancelled="},
        {"hit player outside", "hit player outside cancelled="},
        {"spawn inside", "spawn inside "},
        {"spawn outside", "spawn outside "},
        {"natural spawn inside", "natural spawn inside cancelled="},
        {"settle outside", "settle outside cancelled="},
        {"enter test (entry deny)", "enter test \\(entry deny\\) cancelled="},
        {"allow entry", "allow entry ran="},
        {"enter test (entry allowed)", "enter test \\(entry allowed\\) cancelled="},
        {"deny entry", "deny entry ran="},
        {"leave test (exit deny)", "leave test \\(exit deny\\) cancelled="},
        {"allow exit", "allow exit ran="},
        {"leave test (exit allowed)", "leave test \\(exit allowed\\) cancelled="},
        {"walk to hall edge", "walk to hall edge cancelled="},
        {"enter hall", "enter hall \\(greeting\\) cancelled="},
        {"inside hall", "inside hall cancelled="},
        {"leave hall", "leave hall \\(farewell\\) cancelled="},
        {"teleport into test", "teleport into test at="},
        {"save", "save ran="},
        {"regions.yml", "regions.yml lines="},
        {"adapter notices", "adapter notices="},
    };

    /**
     * The scripted region run. Every difference must be in {@link #KNOWN_DIFFERENCES}, with the
     * exact text each side prints; anything else fails the test.
     */
    @Test
    void theRegionScenarioDecidesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(drive("worldguard-regions").stop().build());
        System.out.println(result.markdown());

        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());
        java.util.regex.Pattern label =
                java.util.regex.Pattern.compile(
                        "Paper 'console: wg: (.+?)( ran=| cancelled=| lines=|=| entity=| at=)");
        List<String> differing = new java.util.ArrayList<>();
        for (String difference : result.differences()) {
            java.util.regex.Matcher matcher = label.matcher(difference);
            differing.add(matcher.find() ? matcher.group(1) : difference);
        }
        org.junit.jupiter.api.Assertions.assertEquals(KNOWN_DIFFERENCES, differing);
    }

    /**
     * The steps that differ today, each documented in docs/PLUGIN-ROADMAP.md (WorldGuard block).
     */
    static final List<String> KNOWN_DIFFERENCES = List.of("adapter notices");
}
