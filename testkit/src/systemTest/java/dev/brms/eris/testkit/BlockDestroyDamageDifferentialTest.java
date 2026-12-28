// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.time.Duration;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * {@code BlockDestroyEvent} and {@code BlockDamageEvent} (ADR-067) on the pinned Paper reference
 * and on Eris: what the event carries and what is left in the world must be the same.
 */
class BlockDestroyDamageDifferentialTest {

    private static final List<String> CASES =
            List.of(
                    "destroy/torch/allowed",
                    "destroy/torch/refused",
                    "destroy/torch/no-drop",
                    "destroy/sign/waterlogged",
                    "damage/stone/allowed",
                    "damage/stone/forced",
                    "damage/obsidian/forced",
                    "damage/torch/allowed",
                    "damage/torch/refused",
                    "damage/torch/insta-false",
                    "damage/creative");

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("block-destroy-damage")
                        .plugin(TestEnvironment.miningDrivePlugin())
                        .awaitConsole("drive enabled", "mining: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(3),
                                "wg: welcome",
                                "wg: scenario done");
        for (String id : CASES) {
            script.awaitConsole(id, "mining: " + id + ": .*");
        }
        return script.stop().build();
    }

    private static String line(DifferentialRun.Observed side, String id) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(t -> t.startsWith("console: mining: " + id + ": "))
                .findFirst()
                .orElse("(missing)");
    }

    @Test
    void destroyingAndMiningMatchPaper() throws Exception {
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
        soft.assertThat(line(result.reference(), "destroy/torch/allowed"))
                .contains("new=")
                .contains("dropped=[TORCHx1]");
        soft.assertThat(line(result.reference(), "destroy/sign/waterlogged"))
                .contains("dropped=[OAK_SIGNx1]");
        soft.assertThat(line(result.reference(), "damage/stone/allowed")).contains("face=");
        soft.assertAll();
    }
}
