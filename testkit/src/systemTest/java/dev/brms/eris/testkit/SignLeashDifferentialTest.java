// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track B1: the sign and leash events on Paper build 133 and on Eris. The game causes
 * everything: the client clicks the entity, the fence, the knot and the signs. No driver calls an
 * event.
 */
class SignLeashDifferentialTest {

    private static final String[] LABELS = {
        "hand refused",
        "hand",
        "take refused",
        "take without drop",
        "take",
        "fence",
        "knot refused",
        "knot",
        "distance refused",
        "distance event",
        "distance",
        "holder gone",
        "editor refused",
        "editor",
        "placed",
        "command refused",
        "command",
    };

    static FixtureScript events() {
        FixtureScript.Builder script =
                FixtureScript.named("sign-leash")
                        .plugin(TestEnvironment.signLeashDrivePlugin())
                        .awaitConsole("drive enabled", "signleash: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "signleash: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theSignAndLeashEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(events());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "leash COW to PLAYER HAND",
                    "PlayerUnleashEntityEvent PLAYER_UNLEASH",
                    "take without drop: holder=none leads=0",
                    "take: holder=none leads=1",
                    "leash COW to LEASH_KNOT",
                    "HOLDER_GONE",
                    "DISTANCE",
                    "open PLACE",
                    "open INTERACT",
                    "command FRONT",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
