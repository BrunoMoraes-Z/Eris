// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-066 Amendment A: plugin chunk tickets on Paper build 133 and on Eris. Add, list, remove, the
 * refusals and what a disabled plugin leaves. When a chunk unloads is left to the GameTests.
 */
class PluginTicketDifferentialTest {

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> text.contains("ticket: "))
                .toList();
    }

    @Test
    void thePluginChunkTicketsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        FixtureScript.named("plugin-tickets")
                                .plugin(TestEnvironment.helloPlugin())
                                .plugin(TestEnvironment.ticketDrivePlugin())
                                .awaitConsole("done", "ticket: done")
                                .collectConsole("ticket: .*")
                                .stop()
                                .build());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "add=true",
                    "at chunk=[Hello, TicketDrive]",
                    "after disable=[TicketDrive[300,300]]",
                    "plugin is not enabled",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
