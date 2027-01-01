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
 * and the diamonds are gone, Eris drops them.
 */
class DeathCloseDifferentialTest {

    private static final String LOST_CASE = "dc: items keep=false";

    @Test
    void theWindowClosesAtTheDeathAsOnPaper() throws Exception {
        FixtureScript script =
                FixtureScript.named("death-close")
                        .plugin(TestEnvironment.deathCloseDrivePlugin())
                        .awaitConsole("enabled", "dc: enabled")
                        .console("deathclose start", "dc: armed")
                        .joinAndStay("ErisBot", Duration.ofMinutes(2), "dc: done")
                        .awaitConsole("events-keep", "dc: events keep=true .*")
                        .awaitConsole("items-keep", "dc: items keep=true .*")
                        .awaitConsole("events-lose", "dc: events keep=false .*")
                        .awaitConsole("items-lose", LOST_CASE + " .*")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(comparable(result.eris()))
                .isEqualTo(comparable(result.reference()))
                .anyMatch(line -> line.contains("events keep=false [death(top=CHEST), close]"))
                .anyMatch(line -> line.contains("items keep=true chest=0 held=5 ground=0"));
        assertThat(lostCase(result.reference())).contains("chest=0 held=0 ground=0");
        assertThat(lostCase(result.eris())).contains("chest=0 held=0 ground=5");
    }

    private static List<String> comparable(Observed side) {
        return side.observations().stream()
                .map(Observation::description)
                .filter(line -> !line.contains(LOST_CASE))
                .toList();
    }

    private static String lostCase(Observed side) {
        return side.observations().stream()
                .map(Observation::description)
                .filter(line -> line.contains(LOST_CASE))
                .findFirst()
                .orElseThrow();
    }
}
