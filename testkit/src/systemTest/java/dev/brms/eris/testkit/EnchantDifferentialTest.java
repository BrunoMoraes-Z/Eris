// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-070 track E: a client presses the buttons of an enchanting table with bookshelves and a fixed
 * seed while a plugin watches, edits and refuses. The offers, what the events say, the item, the
 * lapis and the levels must be as on Paper build 133.
 */
class EnchantDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "watch",
                    "book",
                    "offer-edit",
                    "offer-cancel",
                    "cancel",
                    "costly",
                    "cheap",
                    "empty",
                    "edit",
                    "book-edit",
                    "item-edit",
                    "book-stack",
                    "closed");

    @Test
    void enchantingIsAskedAndAppliedAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("enchant-events")
                        .plugin(TestEnvironment.stationDrivePlugin())
                        .awaitConsole("enabled", "station: enabled")
                        .console("station enchants", "station: enchants armed")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(3), "wg: enchants done");
        for (String name : CASES) {
            for (String part : List.of("offers", "prepare", "event", "after")) {
                script.awaitConsole(
                        name + "-" + part, "station: enchant " + name + " " + part + " .*");
            }
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Both sides could agree on nothing: the watched case must really have enchanted.
        assertThat(result.markdown())
                .containsPattern("enchant watch after item=DIAMOND_SWORDx1\\{[a-z]")
                .containsPattern("enchant watch event item=DIAMOND_SWORDx1 button=2 cost=30");
    }
}
