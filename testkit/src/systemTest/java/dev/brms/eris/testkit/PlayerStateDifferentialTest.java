// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-043 track P1b: {@code PlayerGameModeChangeEvent}, {@code FoodLevelChangeEvent} and {@code
 * EntityRegainHealthEvent} on Paper build 133 and on Eris, and the WorldGuard 7.0.12 flags {@code
 * natural-hunger-drain}, {@code natural-health-regen} and {@code game-mode}. The game causes
 * everything: console commands, {@code Player#setGameMode}, eating with real client packets, cake,
 * effects, hunger, regeneration and peaceful difficulty. No driver calls an event.
 */
class PlayerStateDifferentialTest {

    private static final String[] MODES = {
        "command creative",
        "command refused",
        "command same mode",
        "plugin survival",
        "plugin refused",
        "default forced",
        "default forced refused",
        "default back"
    };

    private static final String[] FOOD = {
        "bread nearly full",
        "bread refused",
        "bread edited",
        "cake allowed",
        "cake refused",
        "cake edited",
        "saturation allowed",
        "saturation refused",
        "saturation edited",
        "hunger allowed",
        "hunger refused",
        "hunger edited"
    };

    private static final String[] HEALTH = {
        "satiated fast",
        "satiated slow",
        "satiated refused",
        "satiated edited",
        "regeneration",
        "regeneration refused",
        "regeneration edited",
        "instant health",
        "instant health refused",
        "instant health edited",
        "peaceful",
        "pig instant health",
        "pig refused",
        "pig regeneration",
        "husk harmed"
    };

    private static final String[] WORLDGUARD = {
        "calm hunger",
        "calm satiated",
        "calm instant health",
        "open hunger",
        "open satiated",
        "open instant health",
        "enter mode region",
        "command inside mode region",
        "plugin inside mode region",
        "leave mode region"
    };

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("player-state-" + scenario)
                .plugin(TestEnvironment.playerDrivePlugin())
                .file("plugins/PlayerDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "player: enabled")
                .awaitConsole("chunks loaded", "player: chunks loaded")
                .awaitConsole("staged", "player: staged")
                .joinAndWalk("ErisBot", Duration.ofMinutes(20), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, List<String> labels) {
        for (String label : labels) {
            script.awaitConsole(label, "player: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static final String[] ACTIONS = {
        "attack",
        "cooldown",
        "cooldown zero",
        "cooldown refused",
        "experience set",
        "experience levels",
        "experience none",
        "sleep by day",
        "sleep forced",
        "hands",
        "death point",
        "break refused",
        "break",
        "drop refused",
        "drop one",
        "drop all",
        "drop empty"
    };

    private static void forceGameMode(DifferentialRun.Target target, Path server)
            throws IOException {
        Path properties = server.resolve("server.properties");
        String text = Files.readString(properties);
        text =
                text.contains("force-gamemode=")
                        ? text.replaceAll("force-gamemode=\\w*", "force-gamemode=true")
                        : text + "\nforce-gamemode=true\n";
        Files.writeString(properties, text);
    }

    static FixtureScript plain() {
        List<String> labels = new ArrayList<>(List.of(MODES));
        labels.addAll(List.of(FOOD));
        labels.addAll(List.of(HEALTH));
        return script(drive("plain").prepare(PlayerStateDifferentialTest::forceGameMode), labels);
    }

    static FixtureScript playerActions() {
        return script(drive("actions"), List.of(ACTIONS));
    }

    static FixtureScript worldGuard() {
        FixtureScript.Builder script =
                drive("worldguard")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        // A grant loads the CraftBukkit facade: the events carry CraftPlayer.
                        .prepare((target, server) -> {
                            if (target == DifferentialRun.Target.ERIS) {
                                ErisTomlFixture.grantNms(server, "PlayerDrive");
                            }
                        })
                        .awaitConsole("player class", "player: craftplayer=\\w+");
        return script(script, List.of(WORLDGUARD));
    }

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                .toList();
    }

    private static void requireSame(Result result) throws IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(rows(result.eris())).noneMatch(row -> row.contains("TIMEOUT"));
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }

    /** Both servers show each of these rows: equal rows alone would also pass if nothing ran. */
    private static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }

    @Test
    void modesFoodAndHealthAreAskedAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(plain());

        requireSame(result);
        requireOnBoth(
                result,
                "command creative: events=[mode new=CREATIVE old=SURVIVAL cause=COMMAND"
                        + " message=empty cancelled=false] | mode=CREATIVE",
                "cause=PLUGIN message=null",
                "cause=DEFAULT_GAMEMODE message=empty",
                "bread nearly full: events=[food level=22 current=17 item=BREADx3",
                "cake allowed: events=[food level=12 current=10 item=none",
                "reason=SATIATED fast=true",
                "reason=SATIATED fast=false",
                "reason=MAGIC_REGEN",
                "reason=MAGIC ",
                "reason=REGEN ");
    }

    /** ADR-072 piece B1: what a plugin makes a player do, and what it reads back. */
    @Test
    void aPluginMakesThePlayerActAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(playerActions());

        requireSame(result);
        requireOnBoth(
                result,
                "cooldown ENDER_PEARL 40",
                "bedEnter OK",
                "bedLeave",
                "break STONE",
                "drop DIRTx5",
                "broken=true block=AIR wear=1");
    }

    @Test
    void worldGuardRulesModesFoodAndHealthAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());

        requireSame(result);
        // The facade player of the NMS grant is what the events carry.
        requireOnBoth(result, "craftplayer=true", "cancelled=true");
    }
}
