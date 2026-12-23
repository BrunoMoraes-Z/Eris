// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 T3: the hopper events against the real WorldGuard 7.0.12 and GriefPrevention 16.18.5 on
 * Paper build 133 and on Eris. The game moves every item between hoppers, a hopper minecart, a
 * dropper, chests and a double chest; no driver calls an event. Compared are the item counts at the
 * end and the kinds of events seen, never their number or order.
 */
class HopperProtectionDifferentialTest {

    /** Keeps the denied hoppers standing so that their items can be counted. */
    private static final String KEEP_HOPPERS =
            "event-handling:\n  break-hoppers-on-denied-move: false\n";

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("hopper-" + scenario)
                .plugin(TestEnvironment.hopperDrivePlugin())
                .file("plugins/HopperDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "hopper: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(8), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, String... labels) {
        for (String label : labels) {
            script.awaitConsole(label, "hopper: " + label + ":.*");
            script.awaitConsole("events " + label, "hopper: events " + label + ":.*");
        }
        return script.stop().build();
    }

    static FixtureScript worldGuard() {
        return script(
                drive("worldguard")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .file("plugins/WorldGuard/config.yml", KEEP_HOPPERS),
                "drain",
                "drain control",
                "fill",
                "fill control",
                "minecart",
                "minecart control",
                "dropper",
                "dropper control",
                "double chest",
                "double chest control");
    }

    static FixtureScript worldGuardBreaking() {
        return script(
                drive("worldguard-break")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN),
                "broken hopper");
    }

    static FixtureScript griefPrevention() {
        return script(
                drive("griefprevention").plugin(TestEnvironment.griefPreventionPlugin()),
                "locked drop",
                "free drop");
    }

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

    private static void requireSame(Result result) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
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
    void worldGuardKeepsProtectedContainersAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());

        requireSame(result);
        requireOnBoth(
                result,
                "drain: chest=16 hopper=0 ground=0 hoppers=1",
                "drain control: chest=0 hopper=16 ground=0 hoppers=1",
                "fill: chest=0 hopper=16 ground=0 hoppers=1",
                "fill control: chest=16 hopper=0 ground=0 hoppers=1",
                "minecart: chest=16 hopper=0 ground=0",
                "minecart control: chest=0 hopper=0 ground=16",
                "dropper: chest=0 hopper=0 ground=16",
                "dropper control: chest=4 hopper=0 ground=12",
                "double chest: chest=16 hopper=0 ground=0 hoppers=1",
                "double chest control: chest=0 hopper=16 ground=0 hoppers=1");
    }

    @Test
    void worldGuardBreaksADeniedHopperAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuardBreaking());

        requireSame(result);
        requireOnBoth(result, "broken hopper: chest=16 hopper=0 ground=0 hoppers=0");
    }

    @Test
    void griefPreventionKeepsALockedDropAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention());

        requireSame(result);
        requireOnBoth(
                result,
                "locked drop: chest=0 hopper=0 ground=5 hoppers=1",
                "free drop: chest=0 hopper=5 ground=0 hoppers=1");
    }
}
