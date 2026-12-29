// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track F0: a client takes a result a plugin put over a crafting grid. With no matching
 * recipe Paper build 133 grows the grid's own stacks; Eris does not, on purpose. With a matching
 * recipe the two must agree.
 */
class CraftRemainderDifferentialTest {

    @Test
    void aPluginResultDoesNotDuplicateTheGrid() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("craft-remainder")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .console("station crafts", "station: crafts armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(2), "wg: crafts done");
        for (String name : List.of("pickup", "shift", "places", "placed", "replaced", "recipe")) {
            script.awaitConsole(name, "station: craft " + name + " size=.*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        // The documented difference: one craft takes one item from each place.
        assertThat(line(result.reference(), "pickup")).contains("1:DIAMONDx30");
        assertThat(line(result.eris(), "pickup")).contains("0:- 1:DIAMONDx15", "EMERALD=1");
        assertThat(line(result.reference(), "shift")).contains("1:DIAMONDx30");
        assertThat(line(result.eris(), "shift")).contains("0:- 1:DIAMONDx15", "EMERALD=1");
        assertThat(line(result.reference(), "placed")).contains("1:DIAMONDx30");
        assertThat(line(result.eris(), "placed")).contains("0:- 1:DIAMONDx15", "EMERALD=1");
        assertThat(line(result.reference(), "places")).contains("5:DIAMONDx30", "9:DIAMONDx4");
        assertThat(line(result.eris(), "places")).contains("5:DIAMONDx15", "6:-", "9:DIAMONDx2");
        // A matching recipe, its result replaced or not: as on Paper.
        assertThat(line(result.eris(), "replaced")).isEqualTo(line(result.reference(), "replaced"));
        assertThat(line(result.eris(), "recipe")).isEqualTo(line(result.reference(), "recipe"));
    }

    private static String line(Observed side, String name) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> text.contains("craft " + name + " size="))
                .map(text -> text.substring(text.indexOf("craft " + name)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(side.target() + " printed no " + name));
    }
}
