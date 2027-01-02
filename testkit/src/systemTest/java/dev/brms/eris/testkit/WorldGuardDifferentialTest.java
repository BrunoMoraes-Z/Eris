// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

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
                            "world configuration",
                            ".*\\[WorldGuard\\] \\(world\\) TNT ignition is PERMITTED\\.")
                    .awaitConsole(
                            "world loaded",
                            ".*\\[WorldGuard\\] Loaded configuration for world 'world'")
                    .awaitConsole("region data", ".*\\[WorldGuard\\] Loading region data\\.\\.\\.")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void worldGuardEnablesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ENABLE);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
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
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(6),
                                "wg: welcome",
                                "wg: scenario done",
                                "Welcome to the hall",
                                "Goodbye from the hall");
        for (String[] step : STEPS) {
            String label = step[0];
            if (NOT_PROVEN.contains(label)) {
                label += " [not proven]";
            }
            script.awaitConsole(label, "wg: " + step[1] + ".*");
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
        {"pvp identity", "pvp identity "},
        {"hit cow inside", "hit cow inside cancelled="},
        {"strider saddle inside", "strider saddle inside cancelled="},
        {"strider ride inside", "strider ride inside cancelled="},
        {"sheep shears inside", "sheep shears inside cancelled="},
        {"horse saddle inside", "horse saddle inside cancelled="},
        {"strider hit inside", "strider hit inside cancelled="},
        {"firework hit inside", "firework hit inside cancelled="},
        {"firework hit outside", "firework hit outside cancelled="},
        {"spawn inside", "spawn inside "},
        {"spawn outside", "spawn outside "},
        {"natural spawn inside", "natural spawn inside cancelled="},
        {"settle outside", "settle outside cancelled="},
        {"walk to hall edge", "walk to hall edge cancelled="},
        {"enter hall", "enter hall \\(greeting\\) cancelled="},
        {"inside hall", "inside hall cancelled="},
        {"leave hall", "leave hall \\(farewell\\) cancelled="},
        {"back to the start", "back to the start cancelled="},
        {"enter test (entry deny)", "enter test \\(entry deny\\) cancelled="},
        {"allow entry", "allow entry ran="},
        {"enter test (entry allowed)", "enter test \\(entry allowed\\) cancelled="},
        {"leave test (exit deny)", "leave test \\(exit deny\\) cancelled="},
        {"deny entry again", "deny entry again ran="},
        {"teleport out of test", "teleport out of test at="},
        {"teleport into test", "teleport into test at="},
        {"tp outside (control)", "tp outside \\(control\\) at="},
        {"tp into test", "tp into test at="},
        {"bed across border", "bed across border cancelled="},
        {"bed outside", "bed outside cancelled="},
        {"door outside", "door outside cancelled="},
        {"door over grass", "door over grass cancelled="},
        {"save", "save ran="},
        {"regions.yml names", "regions.yml regions="},
        {"regions.yml test", "regions.yml test "},
        {"regions.yml hall", "regions.yml hall "},
        {"adapter notices", "adapter notices="},
    };

    /**
     * Steps that agree on both servers but prove nothing: a hit on another player inside a {@code
     * pvp deny} region is not refused on Paper either, with the bot as victim or with a proxy of
     * it, so WorldGuard's PvP branch is not reached by what one client and a synthetic event can
     * build (the same hit on a cow is refused, so the damage path works). The test asserts that
     * both rows still read {@code cancelled=false} on both servers: the day a real second client
     * makes Paper refuse, this fails and the rows must be rewritten as real PvP checks.
     */
    static final List<String> NOT_PROVEN = List.of("hit player inside", "hit player outside");

    /**
     * The steps that differ today: none. The one there was, WorldEdit's notice that it runs without
     * its adapter, went away when the adapter came on (ADR-059).
     */
    static final List<String> KNOWN_DIFFERENCES = List.of();

    /**
     * The events of ADR-064 and ADR-065 at and inside a region that denies coral fading, leaf
     * decay, crop growth and splashing potions, with every action done by the game.
     */
    @Test
    void theRegionGuardsAgainstGrowthAndPotionsAlikeOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                EventScripts.drive("worldguard-events", "worldguard")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN);
        List<String> labels =
                new java.util.ArrayList<>(
                        List.of(
                                "tree at the border",
                                "tree far from the border",
                                "grass at the border"));
        for (String side : List.of("inside", "outside")) {
            for (String what :
                    List.of("coral", "leaf", "wheat", "splash", "lingering", "water", "exp")) {
                labels.add(what + " " + side);
            }
        }
        Result result = DifferentialRun.both(EventScripts.script(script, labels));
        EventScripts.requireSame(result);
        EventScripts.requireOnBoth(
                result,
                "tree at the border: root=SPRUCE_LOG crossed=false",
                "grass at the border: west=true east=false",
                "coral inside: block=TUBE_CORAL_BLOCK",
                "coral outside: block=DEAD_TUBE_CORAL_BLOCK",
                "leaf inside: block=OAK_LEAVES",
                "leaf outside: block=AIR",
                "wheat inside: grown=false",
                "wheat outside: grown=true",
                "splash inside: poisoned=false",
                "splash outside: poisoned=true",
                "lingering inside: clouds=0",
                "lingering outside: clouds=1",
                "water inside: hurt=false",
                "water outside: hurt=true",
                // WorldGuard lets the experience through with these flags, on Paper too.
                "exp inside: orbs=true",
                "exp outside: orbs=true");
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * The scripted region run. Every difference must be in {@link #KNOWN_DIFFERENCES}; the PvP rows
     * must still read vacuous; the synthetic labels must exist in the script.
     */
    @Test
    void theRegionScenarioDecidesTheSameOnPaperAndOnEris() throws Exception {
        List<String> labels = java.util.Arrays.stream(STEPS).map(step -> step[0]).toList();
        org.junit.jupiter.api.Assertions.assertTrue(labels.containsAll(NOT_PROVEN));

        Result result = DifferentialRun.both(drive("worldguard-regions").stop().build());
        System.out.println(result.markdown());

        org.junit.jupiter.api.Assertions.assertEquals(List.of(), result.failures());
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        java.util.regex.Pattern label =
                java.util.regex.Pattern.compile(
                        "Paper 'console: wg: (.+?)( ran=| cancelled=| lines=|=| entity=| at=| heard=\\d)");
        List<String> differing = new java.util.ArrayList<>();
        for (String difference : result.differences()) {
            java.util.regex.Matcher matcher = label.matcher(difference);
            differing.add(matcher.find() ? matcher.group(1) : difference);
        }
        org.junit.jupiter.api.Assertions.assertEquals(KNOWN_DIFFERENCES, differing);

        // Equal rows alone would also pass if no multiple placement happened on either server.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows =
                    side.observations().stream().map(DifferentialRun.Observation::text).toList();
            assertThat(rows)
                    .as("placements on %s", side.target())
                    .anyMatch(line ->
                            line.startsWith(
                                            "console: wg: bed across border cancelled=[true"
                                                    + " event=BlockMultiPlaceEvent")
                                    && line.endsWith(" after=AIR,AIR held=1"))
                    .anyMatch(line ->
                            line.startsWith(
                                            "console: wg: bed outside cancelled=[false"
                                                    + " event=BlockMultiPlaceEvent")
                                    && line.endsWith(" after=RED_BED,RED_BED held=0"));
        }

        for (String step : NOT_PROVEN) {
            for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
                org.junit.jupiter.api.Assertions.assertTrue(
                        side.observations().stream()
                                .map(DifferentialRun.Observation::text)
                                .anyMatch(line ->
                                        line.startsWith(
                                                "console: wg: " + step + " cancelled=false")),
                        step
                                + " is no longer vacuous on "
                                + side.target()
                                + ": rewrite the PvP rows");
            }
        }
    }
}
