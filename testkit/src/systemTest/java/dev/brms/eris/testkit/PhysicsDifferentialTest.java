// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track H1: {@code BlockPhysicsEvent} on Paper build 133 and on Eris. Sand, torch, redstone
 * dust, double plant, portal, water, rail and an observer, each with the listener accepting and
 * cancelling. A row holds the watched blocks, the drops and every event of the scene, identical
 * neighbouring events written once.
 */
class PhysicsDifferentialTest {

    private static final String[] SCENES = {
        "sand", "torch", "dust", "plant", "portal", "water", "rail", "observer"
    };

    private static FixtureScript updates() {
        FixtureScript.Builder script =
                FixtureScript.named("block-physics")
                        .plugin(TestEnvironment.physicsDrivePlugin())
                        .awaitConsole("drive enabled", "phys: enabled");
        for (String mode : new String[] {"accept", "cancel"}) {
            for (String scene : SCENES) {
                script.awaitConsole(scene + " " + mode, "phys: " + scene + " " + mode + ": .*");
            }
        }
        return script.awaitConsole("done", "phys: done").stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theNeighbourUpdatesAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(updates());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if no event fired on either side.
        assertThat(rows(result.eris()))
                .filteredOn(row -> row.startsWith("console: phys: ") && row.contains(" events="))
                .hasSize(SCENES.length * 2)
                .noneMatch(row -> row.contains(" events=0 "));
    }
}
