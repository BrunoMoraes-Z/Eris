// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-069 track 0: what is left in a workstation window a plugin opened comes back as on Paper
 * build 133: after a close by command, with a close handler that keeps, empties or moves the
 * contents, after a quit and after a server stop. The observations must be identical.
 */
class WorkstationDifferentialTest {

    private static final List<String> STATIONS =
            List.of(
                    "workbench",
                    "anvil",
                    "grindstone",
                    "smithing",
                    "stonecutter",
                    "loom",
                    "cartography");

    private static void run(FixtureScript.Builder script, String command, String name) {
        script.console(command, "station: " + name + " done")
                .collectConsole("station: " + name + " (open|event|closed) .*");
    }

    @Test
    void stationWindowsGiveTheirContentsBackAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("workstation")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .hold("ErisBot")
                        .console("station reset", "station: ready");
        for (String station : STATIONS) {
            run(script, "station station " + station, station);
        }
        for (String station : STATIONS) {
            script.console("station result " + station, "station: " + station + " done")
                    .collectConsole("station: " + station + " result .*");
        }
        for (String station : STATIONS) {
            script.console("station probe " + station, "station: " + station + " done")
                    .collectConsole("station: " + station + " probe .*");
        }
        for (String handler : List.of("keep", "clear", "move", "essentials")) {
            run(script, "station " + handler, handler);
        }
        script.console("station quit", "station: quit done")
                .collectConsole("station: quit event .*")
                .hold("ErisBot")
                .console("station count quit", "station: count quit .*")
                .console("station reset", "station: ready")
                .console("station stop", "station: disabled")
                .restart()
                .hold("ErisBot")
                .console("station count stop", "station: count stop .*");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.markdown()).contains("count quit total={APPLE=2, OAK_LOG=3}");
    }

    /** ADR-070 P1: the placed stations and a trader say what they are as on Paper. */
    @Test
    void placedStationsAreTypedAsOnPaper() throws Exception {
        FixtureScript script =
                FixtureScript.named("workstation-placed")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .joinAndWalk(
                                "Walker", Duration.ofMinutes(3), "wg: welcome", "wg: scenario done")
                        .collectConsole("station: .* placed.*")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.markdown())
                .contains("type=WORKBENCH", "type=MERCHANT", "type=ENCHANTING");
    }
}
