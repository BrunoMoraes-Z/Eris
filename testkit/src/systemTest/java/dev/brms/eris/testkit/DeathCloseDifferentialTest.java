// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071: a player dies with a plugin window open and the close handler moves its five diamonds to
 * the player. The order of the two events and what is kept with {@code keepInventory} are as on
 * Paper build 133. Without it they differ on purpose: Paper empties the inventory after the close
 * and the diamonds are gone, Eris drops them. The respawn cases that follow are the same on both:
 * what a handler gives at the respawn stays, and a saved inventory written back exists once. The
 * close reasons and the window at a plugin's teleport (piece G4) come last.
 *
 * <p>Two of the reason cases differ on purpose and are asserted on each side. A window a plugin
 * opened over a chest that is then removed stays open on Paper, which does not test such a window
 * for reach, and closes as {@code CANT_USE} on Eris. A player whose client disconnects is closed by
 * Paper's tick as {@code CANT_USE} when the tick runs before the player is removed (its {@code
 * ServerPlayer#isImmobile} counts a dead connection), and as {@code DISCONNECT} otherwise; Eris
 * always answers {@code DISCONNECT}.
 */
class DeathCloseDifferentialTest {

    private static final String LOST_CASE = "dc: items keep=false";
    private static final String TOTAL_CASE = "dc: lost total=";
    private static final String GONE_CASE = "dc: reason gone ";
    private static final String QUIT_CASE = "dc: reason quit ";

    @Test
    void theWindowClosesAtTheDeathAsOnPaper() throws Exception {
        FixtureScript script =
                FixtureScript.named("death-close")
                        .plugin(TestEnvironment.deathCloseDrivePlugin())
                        .awaitConsole("enabled", "dc: enabled")
                        .console("deathclose start", "dc: armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(4), "dc: done")
                        .awaitConsole("events-keep", "dc: events keep=true .*")
                        .awaitConsole("items-keep", "dc: items keep=true .*")
                        .awaitConsole("events-lose", "dc: events keep=false .*")
                        .awaitConsole("items-lose", LOST_CASE + " .*")
                        .awaitConsole("total-lose", TOTAL_CASE + ".*")
                        .awaitConsole("kit-keep", "dc: kit give keep=true .*")
                        .awaitConsole("kit-lose", "dc: kit give keep=false .*")
                        .awaitConsole("kit-restore", "dc: kit restore keep=false .*")
                        .awaitConsole("reason-plugin", "dc: reason plugin .*")
                        .awaitConsole("reason-given", "dc: reason given .*")
                        .awaitConsole("reason-open-new", "dc: reason open-new .*")
                        .awaitConsole("reason-client", "dc: reason client .*")
                        .awaitConsole("reason-gone", "dc: reason gone .*")
                        .awaitConsole("reason-teleport", "dc: reason teleport .*")
                        .awaitConsole("reason-retain", "dc: reason retain .*")
                        .awaitConsole("reason-own", "dc: reason own .*")
                        .awaitConsole("reason-death", "dc: reason death .*")
                        .awaitConsole("reason-quit", "dc: reason quit .*")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(comparable(result.eris()))
                .isEqualTo(comparable(result.reference()))
                .anyMatch(line -> line.contains("events keep=false [death(top=CHEST), close]"))
                .anyMatch(line -> line.contains("items keep=true chest=0 held=5 ground=0"))
                .anyMatch(line ->
                        line.contains(
                                "kit give keep=false dirt=0 dropped=10 emerald=3"
                                        + " helmet=true after=4 ender=2"))
                .anyMatch(line -> line.contains("kit restore keep=false dirt=10 dropped=0"))
                .anyMatch(line -> line.contains("reason plugin [PLUGIN CHEST"))
                .anyMatch(line -> line.contains("reason given [UNLOADED CHEST"))
                .anyMatch(line -> line.contains("reason open-new [OPEN_NEW CHEST"))
                .anyMatch(line -> line.contains("reason client [PLAYER CHEST"))
                .anyMatch(line -> line.contains("reason teleport [TELEPORT CHEST moved=0]"))
                .anyMatch(line -> line.contains("reason retain []"))
                .anyMatch(line -> line.contains("reason own []"))
                .anyMatch(line -> line.contains("reason death [DEATH CHEST"));
        assertThat(line(result.reference(), LOST_CASE)).contains("chest=0 held=0 ground=0");
        assertThat(line(result.eris(), LOST_CASE)).contains("chest=0 held=0 ground=5");
        assertThat(line(result.reference(), TOTAL_CASE)).endsWith("total=0");
        assertThat(line(result.eris(), TOTAL_CASE)).endsWith("total=5");
        assertThat(line(result.reference(), GONE_CASE)).contains("reason gone []");
        assertThat(line(result.eris(), GONE_CASE)).contains("reason gone [CANT_USE CHEST");
        assertThat(line(result.reference(), QUIT_CASE))
                .containsPattern("reason quit \\[(CANT_USE|DISCONNECT) CHEST");
        assertThat(line(result.eris(), QUIT_CASE)).contains("reason quit [DISCONNECT CHEST");
    }

    private static List<String> comparable(Observed side) {
        return side.observations().stream()
                .map(Observation::description)
                .filter(line -> !line.contains(LOST_CASE) && !line.contains(TOTAL_CASE))
                .filter(line -> !line.contains(GONE_CASE) && !line.contains(QUIT_CASE))
                .toList();
    }

    private static String line(Observed side, String of) {
        return side.observations().stream()
                .map(Observation::description)
                .filter(line -> line.contains(of))
                .findFirst()
                .orElseThrow();
    }
}
