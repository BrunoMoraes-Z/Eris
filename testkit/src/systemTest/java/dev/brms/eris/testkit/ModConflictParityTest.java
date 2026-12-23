// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Log parity without plugins next to a mod whose Mixins reach into members Eris also touches. A
 * widened access or an injection of Eris that the mod's Mixin trips over shows as a new warning.
 * Today: ModernFix's private {@code @Overwrite} of {@code Biome#getTemperature} (ADR-022 Amendment
 * E).
 */
class ModConflictParityTest {

    @Test
    void withModernFixErisLogsNoNewProblems() throws Exception {
        Map<LaunchMode, Boot> boots = new EnumMap<>(LaunchMode.class);
        for (LaunchMode mode : List.of(LaunchMode.OFFICIAL, LaunchMode.ERIS)) {
            Path dir =
                    TestEnvironment.newServer(
                            "mod-conflict-" + mode.name().toLowerCase(java.util.Locale.ROOT),
                            Map.of());
            ModFixtures.conflictSet()
                    .install(TestEnvironment.workRoot().resolve("cache/mods"), dir.resolve("mods"));
            TestEnvironment.warmUp(dir, mode, Boots.READY_TIMEOUT);
            boots.put(mode, Boots.boot(dir, mode, "mod-conflict"));
        }
        Boot official = boots.get(LaunchMode.OFFICIAL);
        Boot eris = boots.get(LaunchMode.ERIS);

        assertThat(official.exitCode()).isZero();
        assertThat(eris.exitCode()).isZero();
        assertThat(eris.lines())
                .as("ModernFix loaded")
                .anyMatch(line -> line.contains("ModernFix"));
        ParityComparison comparison =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        assertThat(comparison.newProblems())
                // ModernFix warns with the boot time, which differs from boot to boot.
                .filteredOn(problem -> !String.valueOf(problem).contains("seconds to load"))
                .as("new WARN/ERROR with ModernFix")
                .isEmpty();
    }
}
