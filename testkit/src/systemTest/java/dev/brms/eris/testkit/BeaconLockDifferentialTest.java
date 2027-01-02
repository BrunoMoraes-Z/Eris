// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track E6: a beacon switches on, gives its effects and switches off while a plugin
 * watches, refuses and changes them, and a client right clicks a locked chest and beacon. What the
 * events say and what the player holds and sees open afterwards must be as on Paper build 133.
 */
class BeaconLockDifferentialTest {

    @Test
    void beaconsAndLocksAreAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("beacon-lock")
                        .plugin(TestEnvironment.beaconDrivePlugin())
                        .awaitConsole("enabled", "beacon: enabled")
                        .console("beacondrive", "beacon: armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(5), "wg: e6 done");
        script.collectConsole("beacon: e6 .*");

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        // Paper refuses with an action bar packet, the untouched check of the game with an overlay
        // chat message: the same on screen, and the client here records only the chat one.
        assertThat(result.failures()).isEmpty();
        assertThat(
                        DifferentialRun.compare(
                                withoutChat(result.reference()), withoutChat(result.eris())))
                .isEmpty();
        // Both sides could agree on nothing: the events must really have been raised.
        assertThat(result.markdown())
                .contains("e6 watch event activated BEACON")
                .containsPattern("e6 watch event effect speed 0 \\d+ primary=true")
                .contains("e6 cancel after speed none")
                .contains("e6 change after regeneration 2")
                .contains("e6 off event deactivated BEACON")
                .contains("e6 removed event deactivated BEACON")
                .contains("e6 lock-watch event check CHEST DEFAULT")
                .contains("e6 lock-allow after open=CHEST")
                .contains("e6 lock-beacon-allow after open=WINDOW");
    }

    private static Observed withoutChat(Observed side) {
        return new Observed(
                side.target(),
                side.observations().stream()
                        .filter(line -> !line.text().startsWith("heard by "))
                        .toList(),
                side.exitCode());
    }
}
