// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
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
        "protected fire blocks=",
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

    @Test
    void worldGuardStopsTheSameFireOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());
        System.out.println(result.markdown());

        result.requireMatch();
    }

    @Test
    void griefPreventionStopsTheSameFireOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention());
        System.out.println(result.markdown());

        result.requireMatch();
    }

    @Test
    void theFireEventsCarryTheSameFieldsOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(fields());
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
