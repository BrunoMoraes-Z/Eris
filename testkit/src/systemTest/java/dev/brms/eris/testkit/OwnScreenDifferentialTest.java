// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 P2: a client clicks, drags, closes and, in creative mode, clears slots in its own screen.
 * The view's facts, what the events say and where the items end up must be as on Paper build 133.
 */
class OwnScreenDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "left-grid",
                    "right-grid",
                    "result-empty",
                    "armor",
                    "main-shift",
                    "hotbar-key",
                    "offhand",
                    "drop-grid",
                    "drop-all-grid",
                    "collect",
                    "offhand-key-grid",
                    "key-grid",
                    "outside",
                    "outside-right",
                    "cancel-grid",
                    "cancel-shift",
                    "write-armor",
                    "write-grid",
                    "drag",
                    "craft-take",
                    "craft-shift",
                    "craft-cancel",
                    "close",
                    "creative");

    @Test
    void theOwnScreenIsSeenAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("own-screen")
                        .plugin(TestEnvironment.ownGridDrivePlugin())
                        .awaitConsole("enabled", "owngrid: enabled")
                        .console("owngrid start", "owngrid: armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(3), "wg: owngrid done")
                        .awaitConsole("survival", "owngrid: facts survival .*")
                        .awaitConsole("creative-facts", "owngrid: facts creative .*");
        for (String name : CASES) {
            script.awaitConsole(name, "owngrid: case " + name + " .*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.markdown()).contains("view=CRAFTING", "view=CREATIVE", "top=CRAFTING/5");
        // Both servers agreeing is not enough: a case whose events fell elsewhere agrees too.
        assertThat(result.markdown()).contains("[drag view=CRAFTING");
        for (String name : CASES) {
            if (List.of("drag", "close", "creative").contains(name)) {
                continue;
            }
            assertThat(result.markdown().lines().filter(l -> l.contains("case " + name + " ")))
                    .as(name)
                    .isNotEmpty()
                    .allMatch(line -> line.contains("case " + name + " [click "));
        }
    }
}
