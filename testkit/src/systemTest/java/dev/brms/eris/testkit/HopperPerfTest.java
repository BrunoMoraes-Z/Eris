// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 section 9: 1000 running hoppers on a real server with no listener, an empty listener, a
 * listener that asks the holders and the real WorldGuard 7.0.12, on Paper build 133 and on Eris.
 * Reported, not asserted: the lines carry the main thread's allocation and CPU time per window of
 * 200 ticks.
 */
@Tag("perf")
class HopperPerfTest {

    private static FixtureScript script(String mode) {
        FixtureScript.Builder script =
                FixtureScript.named("hopperload-" + mode)
                        .plugin(TestEnvironment.hopperLoadPlugin())
                        .file("plugins/HopperLoad/mode.txt", mode);
        if (mode.equals("worldguard")) {
            script.plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.worldGuardPlugin())
                    .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN);
        }
        // One await per stretch shorter than the harness's step timeout.
        script.awaitConsole("built", "load: built .*")
                .awaitConsole("warming", "load: warming .*")
                .awaitConsole("warmed", "load: warmed .*");
        for (int window = 1; window <= 5; window++) {
            script.awaitConsole("window " + window, "load: window " + window + " .*");
        }
        return script.stop().build();
    }

    @Test
    void aThousandHoppers() throws Exception {
        List<String> report = new ArrayList<>();
        for (String mode : new String[] {"none", "empty", "holders", "worldguard"}) {
            for (DifferentialRun.Target target : DifferentialRun.Target.values()) {
                DifferentialRun.Observed side = DifferentialRun.run(script(mode), target);
                List<String> results =
                        side.observations().stream()
                                .map(DifferentialRun.Observation::text)
                                .filter(text -> text.contains("load: window"))
                                .toList();
                assertThat(results).as("%s on %s: %s", mode, target, side).isNotEmpty();
                results.forEach(line -> report.add(target + " " + line));
            }
        }
        report.forEach(line -> System.out.println("ERIS-LOAD " + line));
    }
}
