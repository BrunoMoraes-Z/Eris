// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.time.Duration;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * The pickup events (ADR-067) on the pinned Paper reference and on Eris, with WorldGuard's {@code
 * item-pickup} flag at the end: the events seen and the items held and left must be the same.
 */
class PickupDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "allowed",
                    "delayed",
                    "full",
                    "partial",
                    "cancel/attempt",
                    "cancel/player",
                    "cancel/entity",
                    "replaced/player",
                    "replaced/entity",
                    "edited/meta",
                    "edited/amount",
                    "store/remaining",
                    "total/set",
                    "zero/pass",
                    "zero/cancel",
                    "zero/attempt",
                    "air/pass",
                    "air/attempt",
                    "additem",
                    "removed/pass",
                    "arrow/air",
                    "arrow/zero",
                    "later/full",
                    "later/partial",
                    "later/pass",
                    "later/passpartial",
                    "later/attempt",
                    "later/replaced",
                    "later/laterset",
                    "later/givenback",
                    "type/pass",
                    "type/partial",
                    "amount/attemptpass",
                    "amount/raise",
                    "set/same",
                    "set/edit",
                    "arrow/kept",
                    "arrow/allowed",
                    "arrow/amount",
                    "arrow/cancel",
                    "arrow/replaced",
                    "worldguard/deny",
                    "worldguard/allow");

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("pickup-events")
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .plugin(TestEnvironment.pickupDrivePlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .awaitConsole("worldguard enabled", ".*Enabling WorldGuard.*")
                        .awaitConsole("drive enabled", "pickup: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(6),
                                "wg: welcome",
                                "wg: scenario done");
        for (String id : CASES) {
            script.awaitConsole(id, "pickup: " + id + ": .*");
        }
        return script.stop().build();
    }

    private static String line(DifferentialRun.Observed side, String id) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(t -> t.startsWith("console: pickup: " + id + ": "))
                .findFirst()
                .orElse("(missing)");
    }

    @Test
    void pickingUpMatchesPaper() throws Exception {
        DifferentialRun.Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());

        SoftAssertions soft = new SoftAssertions();
        for (String id : CASES) {
            String paper = line(result.reference(), id);
            soft.assertThat(line(result.eris(), id))
                    .as(id)
                    .isEqualTo(paper)
                    .doesNotContain("(missing)");
        }
        // The events did fire on the reference.
        soft.assertThat(line(result.reference(), "allowed")).contains("player:APPLE");
        soft.assertThat(line(result.reference(), "arrow/allowed")).contains("arrow:ARROW");
        soft.assertThat(line(result.reference(), "worldguard/deny")).contains("ground APPLE=5");
        soft.assertAll();
    }
}
