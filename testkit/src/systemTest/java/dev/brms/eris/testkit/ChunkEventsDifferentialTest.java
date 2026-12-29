// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track K: the chunk, chunk entity and player chunk events against Paper build 133. The
 * game causes everything; the fixture reads what was heard after each step, because Eris delivers a
 * load up to one tick later than Paper.
 */
class ChunkEventsDifferentialTest {

    private static final String[] LABELS = {
        "load: events=",
        "load: neighbour",
        "unload: events=",
        "unload: entities",
        "reload: old=",
        "reload: diamonds",
        "reload: entities",
        "player: load=",
        "player: unload=",
    };

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    @Test
    void theChunkEventsAreTheSameOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("chunk-events")
                        .plugin(TestEnvironment.chunkEventsDrivePlugin())
                        .awaitConsole("drive enabled", "chunks: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "chunks: " + label + ".*");
        }

        Result result = DifferentialRun.both(script.stop().build());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String expected :
                    List.of(
                            "load: events=1 new=1 populate=1",
                            "load: neighbour from the handler=true",
                            "diamonds=5 gone=true",
                            "unload: entities had the stand=true",
                            "reload: diamonds=5 emeralds=1",
                            "reload: entities had the stand=true",
                            "player: load=true",
                            "player: unload=true")) {
                assertThat(rows(side))
                        .as("%s on %s", expected, side.target())
                        .anyMatch(row -> row.contains(expected));
            }
        }
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }
}
