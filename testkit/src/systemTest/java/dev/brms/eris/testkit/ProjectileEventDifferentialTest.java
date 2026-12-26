// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * {@code ProjectileLaunchEvent}, the egg events and {@code EntityChangeBlockEvent} of falling
 * blocks on Paper build 133 and on Eris, each allowed and refused: dispensers, eggs of a real
 * player and falling sand, all done by the game.
 *
 * <p>One deliberate difference: a dispenser whose projectile a plugin refused is emptied on Paper
 * and keeps the item on Eris, which never loses one to a refusal.
 */
class ProjectileEventDifferentialTest {

    private static final String[] CASES = {
        "dispense arrow",
        "refused dispense arrow",
        "dispense snowball",
        "refused dispense snowball",
        "dispense egg",
        "refused dispense egg",
        "sand falls",
        "refused take-off",
        "refused landing",
        "landing caught",
        "egg pigs",
        "egg none",
        "egg stopped"
    };

    private static final String[] EXPECTED = {
        "dispense arrow: kept=false entities=\\{ARROW=1\\} events=\\[launch ARROW Arrow\\]",
        "refused dispense arrow: kept=\\S+ entities=\\{\\} events=\\[launch ARROW Arrow\\]",
        "sand falls: top=AIR bottom=SAND",
        "refused take-off: top=SAND bottom=AIR entities=\\{\\}",
        "refused landing: top=AIR bottom=AIR entities=\\{\\}",
        "landing caught: top=AIR bottom=AIR entities=\\{[A-Z_]*ITEM=1\\}",
        "egg pigs: hit=true entities=\\{PIG=2\\}",
        "egg none: hit=true entities=\\{\\}",
        "egg stopped: hit=true entities=\\{\\}",
    };

    private static final Pattern REFUSED_DISPENSE =
            Pattern.compile("(proj: refused dispense \\w+: kept=)(true|false)");

    @Test
    void projectilesAndFallingBlocksFireAlikeOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("projectile-events")
                        .plugin(TestEnvironment.projectileDrivePlugin())
                        .awaitConsole("drive enabled", "proj: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : CASES) {
            script.awaitConsole(label, "proj: " + label + ":.*");
        }

        Result result = DifferentialRun.both(script.stop().build());

        System.out.println(result.markdown());
        // Paper loses the item, Eris keeps it; everything else is the same.
        assertThat(rows(result.eris()).stream().map(ProjectileEventDifferentialTest::unkept))
                .containsExactlyElementsOf(
                        rows(result.reference()).stream()
                                .map(ProjectileEventDifferentialTest::unkept)
                                .toList());
        for (String item : new String[] {"arrow", "snowball", "egg"}) {
            assertThat(rows(result.reference()))
                    .anyMatch(row -> row.contains("refused dispense " + item + ": kept=false"));
            assertThat(rows(result.eris()))
                    .anyMatch(row -> row.contains("refused dispense " + item + ": kept=true"));
        }
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String pattern : EXPECTED) {
                assertThat(rows(side))
                        .as("%s on %s", pattern, side.target())
                        .anyMatch(row -> row.matches(".*" + pattern + ".*"));
            }
        }
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }

    private static String unkept(String row) {
        return REFUSED_DISPENSE.matcher(row).replaceAll("$1*");
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }
}
