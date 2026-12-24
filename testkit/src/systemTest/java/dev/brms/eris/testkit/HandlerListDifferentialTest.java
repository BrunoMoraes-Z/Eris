// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-042 on the pinned Paper reference and on Eris: the {@code handlerdrive} fixture registers two
 * listeners on an event of its own, reads them back from the event's {@code HandlerList} and from
 * {@code HandlerList.getRegisteredListeners(plugin)}, removes them by listener, by plugin and all
 * at once, and registers a {@code RegisteredListener} by hand. Every line must be the same.
 */
class HandlerListDifferentialTest {

    private static final List<String> STEPS =
            List.of(
                    "registered-list",
                    "registered-plugin",
                    "fire",
                    "fire-cancelled",
                    "after-listener",
                    "fire-after-listener",
                    "after-plugin",
                    "plugin-after-plugin",
                    "fire-after-plugin",
                    "by-hand",
                    "fire-by-hand",
                    "fire-by-hand-cancelled",
                    "any",
                    "duplicate",
                    "fire-after-unregister",
                    "fire-after-all",
                    "any-after-all",
                    "shared-list",
                    "shared-fire");

    @Test
    void theHandlerListBehavesAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("handler-list")
                        .plugin(TestEnvironment.handlerdrivePlugin())
                        .awaitConsole("enabled", "handlers: enabled")
                        .console("handlerdrive", "handlers: done yes");
        for (String step : STEPS) {
            script.awaitConsole(step, "handlers: " + step + " .*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.markdown())
                .contains("handlers: registered-list size=2 order=LOW,HIGH/ignore");
        assertThat(result.markdown()).contains("handlers: fire-after-plugin ran=[]");
        assertThat(result.markdown()).contains("handlers: any-after-all false");
        assertThat(result.markdown()).contains("handlers: shared-fire got=[Probe, LoudProbe]");
    }
}
