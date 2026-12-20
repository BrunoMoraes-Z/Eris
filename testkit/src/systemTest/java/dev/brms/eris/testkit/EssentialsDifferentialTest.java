// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * M3 acceptance of EssentialsX (roadmap, F5 target list): the real EssentialsX and EssentialsXSpawn
 * (2.21.0, used as black boxes) enable on Paper and on Eris, a player joins, and the console
 * answers the same to a few commands. A difference, or a plugin that does not enable, is a finding
 * about Eris: the unsupported-method errors name what is missing.
 */
class EssentialsDifferentialTest {

    static final FixtureScript ESSENTIALS =
            FixtureScript.named("essentials")
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.essentialsSpawnPlugin())
                    // EssentialsX probes NMS by class name (it needs
                    // org.bukkit.craftbukkit.CraftServer),
                    // so it is on the admin allow-list of ADR-013 (the grant is Eris-only; Paper
                    // ignores the file).
                    .file("config/eris/nms-plugins.txt", "Essentials\nEssentialsSpawn\n")
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    .awaitConsole("spawn enabled", ".*EssentialsSpawn.*Starting Metrics.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    /** Eris alone: the quick loop while the plugin does not enable yet. */
    @Test
    void essentialsEnablesOnEris() throws Exception {
        DifferentialRun.Observed observed =
                DifferentialRun.run(ESSENTIALS, DifferentialRun.Target.ERIS);
        observed.observations().forEach(o -> System.out.println(o));
        org.assertj.core.api.Assertions.assertThat(observed.observations())
                .allMatch(
                        o -> o.status() == DifferentialRun.Status.OBSERVED, "every step observed");
    }

    @Test
    void essentialsBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
