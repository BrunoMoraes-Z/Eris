// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 T1: the fire events against the real WorldGuard 7.0.12 and GriefPrevention 16.18.5 on
 * Paper build 133 and on Eris. The game causes everything: fire and lava are placed with {@code
 * /setblock}, lightning and fireballs are summoned, and flint and steel, fire charges and the claim
 * shovel are right clicks of the client. No driver calls an event.
 */
class FireProtectionDifferentialTest {

    /** WorldGuard judges spreading fire and lava fire only with this on (ADR-039). */
    private static final String HIGH_FREQUENCY = "regions:\n  high-frequency-flags: true\n";

    /** GriefPrevention's default stops fire everywhere, which would leave no control to burn. */
    private static final String FIRE_ON =
            "GriefPrevention:\n  FireSpreads: true\n  FireDestroys: true\n";

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("fire-" + scenario)
                .plugin(TestEnvironment.fireProbePlugin())
                .plugin(TestEnvironment.fireDrivePlugin())
                .file("plugins/FireDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "fire: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(9), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript.Builder report(FixtureScript.Builder script, String... labels) {
        for (String label : labels) {
            script.awaitConsole(label, "fire: " + label + ".*");
        }
        return script;
    }

    private static final String[] FIRE_STAGES = {
        "control burn:",
        "control spread:",
        "control tnt:",
        "control lava:",
        "protected burn:",
        "protected spread:",
        "protected tnt:",
        "protected lava:",
        "events fire:",
    };

    static FixtureScript worldGuard() {
        FixtureScript.Builder script =
                drive("worldguard")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .file("plugins/WorldGuard/config.yml", HIGH_FREQUENCY);
        report(script, FIRE_STAGES);
        report(
                script,
                // Only WorldGuard's answer is deterministic here: GriefPrevention lets lava light
                // fire in a claim and then removes it block by block.
                "protected fire blocks=",
                "lightning inside:",
                "lightning outside:",
                "lightning denied region:",
                "events lightning:",
                "fireball inside:",
                "fireball outside:",
                "fireball of the bot, lighter denied:",
                "events fireball:",
                "stranger flint:",
                "stranger charge:",
                "member flint:",
                "member charge:",
                "member without lighter flint:",
                "member without lighter charge:",
                "outside flint:",
                "outside charge:",
                "events uses:");
        return script.stop().build();
    }

    static FixtureScript griefPrevention() {
        FixtureScript.Builder script =
                drive("griefprevention")
                        .plugin(TestEnvironment.griefPreventionPlugin())
                        .file("plugins/GriefPreventionData/config.yml", FIRE_ON);
        report(script, FIRE_STAGES);
        report(
                script,
                "lightning inside:",
                "lightning outside:",
                "events lightning:",
                "fireball inside:",
                "fireball outside:",
                "fireball of the bot, own claim:",
                "events fireball:",
                "stranger flint:",
                "stranger charge:",
                "member flint:",
                "member charge:",
                "outside flint:",
                "outside charge:",
                "events uses:");
        return script.stop().build();
    }

    static FixtureScript fields() {
        FixtureScript.Builder script = drive("fields");
        report(
                script,
                "spread wool gone=",
                "lava wool gone=",
                "replaced spread:",
                "cancelled spread:",
                "events spread:",
                "events lava:",
                "events replaced:",
                "events refused:",
                "events bolt:",
                "events ball:",
                "events owned:",
                "events blast:",
                "player flint:",
                "player charge:",
                "events flint:",
                "refused by the listener flint:",
                "refused by the listener charge:",
                "events cancel:");
        return script.stop().build();
    }

    /**
     * WorldGuard's {@code lightning deny} stops the bolt itself through {@code
     * LightningStrikeEvent}, which Eris does not fire; its fire is still refused through {@code
     * BlockIgniteEvent}, so the blocks are the same and only the refused events differ.
     */
    private static final Known LIGHTNING_STRIKE_NOT_FIRED =
            new Known(
                    "outside ignite LIGHTNING entity=LIGHTNING_BOLT cancelled=false .",
                    "outside ignite LIGHTNING entity=LIGHTNING_BOLT cancelled=false ; storm ignite"
                            + " LIGHTNING entity=LIGHTNING_BOLT cancelled=true .");

    /** Eris's wrapper of a fireball is a {@code Projectile} and not a {@code Fireball}. */
    private static final Known FIREBALL_WRAPPER =
            new Known(
                    "entity=SMALL_FIREBALL fireball=true", "entity=SMALL_FIREBALL fireball=false");

    /** A text of a Paper row and what the same row reads on Eris. */
    private record Known(String paper, String eris) {}

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                // The game's own echo of the harness's console commands to an operator: whether
                // the bot is one yet when it arrives is a matter of timing.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    /**
     * Every step happened on both servers and every row is equal, except the {@code known} texts,
     * each of which must be found exactly once.
     */
    private static void requireSame(Result result, Known... known) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = rows(result.reference());
        List<String> eris = new java.util.ArrayList<>(rows(result.eris()));
        for (Known difference : known) {
            List<Integer> found = new java.util.ArrayList<>();
            for (int i = 0; i < eris.size() && i < paper.size(); i++) {
                if (paper.get(i).contains(difference.paper())
                        && eris.get(i).contains(difference.eris())) {
                    found.add(i);
                }
            }
            assertThat(found).as("known difference %s", difference).hasSize(1);
            int row = found.get(0);
            eris.set(row, eris.get(row).replace(difference.eris(), difference.paper()));
        }
        assertThat(eris).containsExactlyElementsOf(paper);
    }

    private static void requireQuiet(Result result) throws java.io.IOException {
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * The Eris log is quiet apart from one known gap of GriefPrevention (docs/PLUGIN-ROADMAP.md):
     * after a claim is made its auto-extend task asks for {@code Chunk#getChunkSnapshot}, which is
     * not implemented. The handler is isolated and the claim exists. Each of the two claims of the
     * script logs it once, and nothing else may be logged.
     */
    private static void requireQuietButForChunkSnapshots(Result result) throws java.io.IOException {
        List<String> lines =
                QuietLog.output(
                        java.nio.file.Path.of(
                                System.getProperty("eris.test.work"),
                                "servers",
                                "diff-" + result.script().name() + "-eris"));
        List<String> rest = new java.util.ArrayList<>();
        int gaps = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("Plugin GriefPrevention threw while handling")
                    && i + 1 < lines.size()
                    && lines.get(i + 1).contains("Chunk#getChunkSnapshot")) {
                gaps++;
                i++;
                while (i + 1 < lines.size() && lines.get(i + 1).matches("\\s+(at |\\.\\.\\.).*")) {
                    i++;
                }
            } else {
                rest.add(lines.get(i));
            }
        }
        assertThat(gaps).as("claims whose auto-extend task failed").isEqualTo(2);
        assertThat(QuietLog.problems(rest)).as("quiet Eris log apart from the known gap").isEmpty();
    }

    /**
     * Both servers show each of these texts: equal rows alone would also pass if nothing burned.
     */
    private static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }

    private static final String[] BURNED_AND_PROTECTED = {
        "control burn: burnt=true",
        "control spread: burnt=true",
        "control tnt: gone=true",
        "control lava: burnt=true",
        "protected burn: wool=12/12",
        "protected spread: wool=6/6",
        "protected tnt: TNT",
        "protected lava: wool=9/9",
        "inside burn cancelled=true",
        "outside burn cancelled=false",
        "outside ignite SPREAD entity=- cancelled=false",
        "outside ignite LAVA entity=- cancelled=false",
        "outside spread cancelled=false",
    };

    @Test
    void worldGuardStopsTheSameFireOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());

        requireSame(result, LIGHTNING_STRIKE_NOT_FIRED);
        requireQuiet(result);
        requireOnBoth(result, BURNED_AND_PROTECTED);
        requireOnBoth(
                result,
                "protected fire blocks=0",
                "inside ignite SPREAD entity=- cancelled=true",
                "inside ignite LAVA entity=- cancelled=true",
                "lightning denied region: AIR",
                "fireball inside: AIR",
                "fireball outside: FIRE",
                "nolighter ignite FLINT_AND_STEEL entity=PLAYER cancelled=true",
                "nolighter ignite FIREBALL entity=PLAYER cancelled=true",
                "stranger flint: above=AIR",
                "member flint: above=FIRE",
                "member charge: above=FIRE",
                "member without lighter flint: above=AIR damage=0",
                "member without lighter charge: above=AIR count=4");
    }

    @Test
    void griefPreventionStopsTheSameFireOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention());

        requireSame(result);
        requireQuietButForChunkSnapshots(result);
        requireOnBoth(result, BURNED_AND_PROTECTED);
        requireOnBoth(
                result,
                "inside spread cancelled=true",
                "lightning inside: AIR",
                "lightning outside: FIRE",
                "inside ignite LIGHTNING entity=LIGHTNING_BOLT cancelled=true",
                "stranger flint: above=AIR",
                "member flint: above=FIRE",
                "outside flint: above=FIRE");
    }

    @Test
    void theFireEventsCarryTheSameFieldsOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(fields());

        requireSame(result, FIREBALL_WRAPPER);
        requireQuiet(result);
        requireOnBoth(
                result,
                "spread wool gone=true",
                "lava wool gone=true",
                "replaced spread: GLASS wool=WHITE_WOOL",
                "cancelled spread: AIR wool=WHITE_WOOL",
                "spread ignite SPREAD entity=- at=201,209,200 from=200,209,200",
                "spread burn at=202,209,200",
                "lava ignite LAVA entity=- at=212,210,200 from=212,209,200 fromType=LAVA",
                "bolt ignite LIGHTNING",
                "owned ignite FIREBALL",
                "blast ignite EXPLOSION entity=FIREBALL",
                "refused by the listener flint: above=AIR damage=0",
                "refused by the listener charge: above=AIR count=4");
    }
}
