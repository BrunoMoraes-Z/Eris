// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track X1: the experience events on Paper build 133 and on Eris, with WorldGuard. The bot
 * picks up summoned orbs, mends with them, gets orbs that may merge and collects the experience of
 * broken furnaces; only totals that do not depend on how orbs drift and merge are printed. The
 * grindstone needs a client's click and is covered by the GameTests.
 *
 * <p>Two rows differ by design: after a partial mend Paper's {@code PlayerExpChangeEvent} names the
 * whole value of the orb and pays it, although the repair already cost a part; Eris pays the rest.
 */
class ExperienceDifferentialTest {

    private static final String[] LABELS = {
        "pickup none",
        "pickup refuse",
        "pickup gain",
        "pickup cooldown",
        "pickup levels",
        "pickup orb",
        "wait plugin",
        "mend none",
        "mend refuse",
        "mend edit",
        "give mend",
        "give mend-refuse",
        "give plain",
        "merge none",
        "merge none picked",
        "merge refuse",
        "merge refuse picked",
        "furnace none",
        "furnace none picked",
        "furnace edit",
        "furnace edit picked",
        "furnace worldguard",
        "furnace worldguard picked",
    };

    private static final List<String> OWN_ROWS = List.of("xp: mend none:", "xp: mend edit:");

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("experience-events")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .plugin(TestEnvironment.xpDrivePlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .awaitConsole("drive enabled", "xp: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "xp: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    private static boolean own(String row) {
        return OWN_ROWS.stream().anyMatch(row::contains);
    }

    private static List<String> shared(DifferentialRun.Observed side) {
        return rows(side).stream().filter(row -> !own(row)).toList();
    }

    @Test
    void theExperienceEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(shared(result.eris())).containsExactlyElementsOf(shared(result.reference()));
        // Ten points, eight damage: four pay the repair, six are left.
        assertThat(rows(result.eris())).anyMatch(row -> row.contains("xp: mend none: total=6 "));
        assertThat(rows(result.reference()))
                .anyMatch(row -> row.contains("xp: mend none: total=10 "));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "pickup refuse: total=0 orbs=1",
                    "pickup gain: total=20 orbs=0",
                    "cooldown PICKUP_ORB 2",
                    "pickup orb: total=8 orbs=0",
                    "orb value=7 count=1",
                    "wait plugin: read=10",
                    "cooldown PLUGIN 7",
                    "give mend: total=6 damage=0",
                    "merge none: asked=true",
                    "merge none picked: total=123 orbs=0",
                    "merge refuse picked: total=123 orbs=0",
                    "furnace none picked: total=10",
                    "furnace edit picked: total=3",
                    "furnace worldguard picked: total=0",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
