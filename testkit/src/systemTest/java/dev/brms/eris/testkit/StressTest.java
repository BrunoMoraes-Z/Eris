// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import dev.brms.eris.testkit.Boots.Command;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The pinned set of popular server-side mods, booted official vs Eris with the same parity
 * assertions plus a Mixin conflict check. Stands in for the ATM10 pack until it is available.
 */
class StressTest {

    /** Failures Mixin reports when two Mixins (or a Mixin and a class) clash. */
    private static final Pattern MIXIN_FAILURE =
            Pattern.compile(
                    "InvalidInjectionException|InvalidMixinException|MixinApplyError"
                            + "|MixinTransformerError|Mixin apply failed|Critical injection failure"
                            + "|Mixin transformation of .* failed|InjectionError");

    static boolean involvesEris(LogEntry entry) {
        String text = LogNormalizer.key(entry);
        return text.contains("dev.brms.eris")
                || text.contains("eris.mixins")
                || entry.logger().startsWith("eris/");
    }

    @Test
    void modPackBootsLikeOfficialNeoForge() throws Exception {
        Map<LaunchMode, Boot> boots =
                Boots.threeWay(
                        "stress",
                        true,
                        MixinAuditTest.VERIFY,
                        List.of(
                                new Command(
                                        "eris status",
                                        line -> line.contains("Eris platform | plugins active"))));
        Boot official = boots.get(LaunchMode.OFFICIAL);
        Boot eris = boots.get(LaunchMode.ERIS);
        Boot noPlatform = boots.get(LaunchMode.ERIS_NO_PLATFORM);

        assertThat(official.exitCode()).as("official exit code").isZero();
        assertThat(eris.exitCode()).as("eris exit code").isZero();
        assertThat(noPlatform.exitCode()).as("eris --eris-no-platform exit code").isZero();

        ParityComparison withPlatform =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        assertThat(withPlatform.newProblems()).as("new WARN/ERROR with the platform").isEmpty();
        assertThat(withPlatform.platformLinesSeen()).isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(withPlatform.extra()).as("extra lines with the platform").isEmpty();
        assertThat(withPlatform.missing()).as("missing lines with the platform").isEmpty();

        ParityComparison without =
                ParityComparison.compare(official.entries(), noPlatform.entries(), false);
        assertThat(without.newProblems()).isEmpty();
        assertThat(without.extra()).isEmpty();
        assertThat(without.missing()).isEmpty();

        // Mixin conflict check: nothing Mixin-related at WARN or worse that involves Eris, and no
        // Mixin failure signature anywhere in the Eris log.
        assertThat(eris.answers().get(0)).contains("MinecraftServerMixin");
        assertThat(
                        eris.entries().stream()
                                .filter(LogEntry::isWarnOrWorse)
                                .filter(StressTest::involvesEris)
                                .map(LogNormalizer::key))
                .as("Mixin warnings or errors involving Eris")
                .isEmpty();
        assertThat(eris.lines().stream().filter(l -> MIXIN_FAILURE.matcher(l).find()))
                .as("Mixin failure signatures")
                .isEmpty();
    }
}
