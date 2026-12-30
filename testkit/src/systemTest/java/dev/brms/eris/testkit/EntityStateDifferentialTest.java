// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-050 E2b: the entity state events against the real WorldGuard 7.0.12 on Paper build 133 and on
 * Eris. The game causes everything: {@code /summon}, fire, lava, sunlight, water, and a bow and
 * bones used by the client. No driver calls an event.
 *
 * <p>ADR-052: the mob target events, caused by the game's own goals, and GriefPrevention's lure
 * mark, which follows them.
 */
class EntityStateDifferentialTest {

    private static final String[] TARGETS = {
        "tempt refused",
        "tempt allowed",
        "zombie refused",
        "zombie allowed",
        "wolf pack",
        "plugin write",
    };

    private static final String[] LURE = {"lured", "bamboo gone", "attacked"};

    private static final String ZAPS_REFUSED =
            "weather:\n  disable-pig-zombification: true\n"
                    + "  disable-villager-witchification: true\n"
                    + "  disable-powered-creepers: true\n";

    private static final String[] ZAPS = {"zap pig", "zap villager", "zap creeper"};

    private static final String[] OTHERS = {
        "fire refused", "fire control", "lava refused", "lava control", "sun shortened",
        "sun control", "tame refused", "tame control", "arrow refused", "arrow control",
        "drown refused", "drown control", "cure",
    };

    private static final String[] EFFECTS = {
        "give",
        "weaker",
        "stronger",
        "clear refused",
        "remove refused",
        "clear",
        "give refused",
        "expiry",
        "expiry refused",
        "clear all",
        "expiry reentry",
        "clear glow",
        "plugin write",
        "cloud refused",
        "cloud",
        "splash",
    };

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("state-" + scenario)
                .plugin(TestEnvironment.stateDrivePlugin())
                .plugin(TestEnvironment.worldEditPlugin())
                .plugin(TestEnvironment.worldGuardPlugin())
                .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                .file("plugins/StateDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "state: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(8), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, String[]... rows) {
        for (String[] labels : rows) {
            for (String label : labels) {
                script.awaitConsole(label, "state: " + label + ": .*");
            }
        }
        return script.stop().build();
    }

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    private static void requireSame(Result result) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /** Both servers show each of these: equal rows alone would also pass if nothing happened. */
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
    void theEntityStateEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script(drive("events"), ZAPS, OTHERS));

        requireSame(result);
        requireOnBoth(
                result,
                "zap pig: now=ZOMBIFIED_PIGLIN",
                "PigZapEvent PIG",
                "zap villager: now=WITCH hurt=true",
                "zap creeper: now=CREEPER hurt=true powered=true",
                "fire refused: alight=false",
                "fire control: alight=true",
                "lava refused: alight=false",
                "lava control: alight=true",
                "sun shortened: alight=true short=true",
                "sun control: alight=true short=false",
                "tame refused: tamed=false",
                "tame control: tamed=true",
                "arrow refused: hurt=true alight=false",
                "arrow control: hurt=true alight=true",
                "drown refused: now=ZOMBIE asks=1",
                "drown control: now=DROWNED",
                "cure: now=VILLAGER");
    }

    @Test
    void worldGuardRefusesTheSameZapsOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        script(
                                drive("zaps").file("plugins/WorldGuard/config.yml", ZAPS_REFUSED),
                                ZAPS));

        requireSame(result);
        requireOnBoth(
                result,
                "zap pig: now=PIG hurt=false",
                "zap villager: now=VILLAGER hurt=false",
                "zap creeper: now=CREEPER hurt=true powered=false");
    }

    @Test
    void thePotionEffectEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script(drive("effects"), EFFECTS));

        requireSame(result);
        requireOnBoth(
                result,
                "ADDED COMMAND speed",
                "CHANGED COMMAND speed override=false",
                "CLEARED COMMAND speed",
                "REMOVED EXPIRATION haste",
                "expiry refused: [resistance:0]",
                "ADDED PLUGIN speed",
                "AreaEffectCloudApplyEvent [COW]",
                "ADDED AREA_EFFECT_CLOUD speed",
                "ADDED POTION_SPLASH poison");
    }

    @Test
    void theTargetEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script(drive("targets"), TARGETS));

        requireSame(result);
        requireOnBoth(
                result,
                "tempt refused: follows=false",
                "tempt allowed: follows=true",
                "EntityTargetLivingEntityEvent COW TEMPT target=PLAYER cancelled=true",
                "EntityTargetLivingEntityEvent COW TEMPT target=PLAYER cancelled=false",
                "zombie refused: target=-",
                "zombie allowed: target=PLAYER",
                "ZOMBIE CLOSEST_PLAYER target=PLAYER cancelled=true",
                "WOLF TARGET_ATTACKED_ENTITY target=PLAYER",
                "WOLF TARGET_ATTACKED_NEARBY_ENTITY target=PLAYER",
                "plugin write: target=PIG events=[]");
    }

    @Test
    void griefPreventionsLureMarkComesAndGoesAsOnPaper() throws Exception {
        Result result =
                DifferentialRun.both(
                        script(
                                drive("lure").plugin(TestEnvironment.griefPreventionPlugin()),
                                LURE));

        requireSame(result);
        requireOnBoth(
                result,
                "lured: mark=[griefprevention:",
                "bamboo gone: mark=[griefprevention:",
                "attacked: mark=[]",
                "PANDA TEMPT target=PLAYER",
                "PANDA TARGET_ATTACKED_ENTITY target=PLAYER");
    }
}
