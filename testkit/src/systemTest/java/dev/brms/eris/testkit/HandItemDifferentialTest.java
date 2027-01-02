// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track I1: hands, armour, block picking, armour stand, item frame, flower pot, lectern and
 * book events on Paper build 133 and on Eris. A client sends the packets a player's would, and each
 * row holds the events heard and what is held afterwards.
 */
class HandItemDifferentialTest {

    private static final String[] LABELS = {
        "swap refused",
        "swap",
        "swap edited",
        "pick refused",
        "pick edited",
        "armour on",
        "armour off",
        "stand refused",
        "stand",
        "stand take",
        "frame place refused",
        "frame place edited",
        "frame rotate refused",
        "frame rotate",
        "frame remove refused",
        "frame remove",
        "pot fill refused",
        "pot fill",
        "pot take refused",
        "pot take",
        "lectern insert refused",
        "lectern insert edited",
        "lectern open",
        "page refused",
        "page",
        "page edited",
        "page back",
        "book save refused",
        "book save",
        "book save edited",
        "book sign",
    };

    static FixtureScript actions() {
        FixtureScript.Builder script =
                FixtureScript.named("hand-item-events")
                        .plugin(TestEnvironment.handItemDrivePlugin())
                        .awaitConsole("drive enabled", "handitem: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(5),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "handitem: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theHandItemEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(actions());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "swap refused: main=stonex5 off=dirtx3 events=[swap",
                    "swap: main=dirtx3 off=stonex5 events=[swap",
                    "held=4",
                    "events=[armor HEAD",
                    "events=[stand HEAD",
                    "events=[frame PLACE",
                    "events=[frame REMOVE",
                    "events=[pot ",
                    "events=[insert ",
                    "events=[page RIGHT",
                    "events=[book 0",
                    "events=[book -1",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
