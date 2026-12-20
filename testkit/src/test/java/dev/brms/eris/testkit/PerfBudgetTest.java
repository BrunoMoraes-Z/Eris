// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The perf gate with injected numbers: it must pass in noise and fail when it should. */
class PerfBudgetTest {

    private static Stats of(double... values) {
        return Stats.of(java.util.Arrays.stream(values).boxed().toList());
    }

    private static final Stats BOOT = of(22.2, 22.6, 22.9, 22.4, 22.5);
    private static final Stats MSPT = of(0.200, 0.205, 0.210, 0.198, 0.207);

    private static Stats shifted(double[] values, double by) {
        return of(java.util.Arrays.stream(values).map(v -> v + by).toArray());
    }

    private static final double[] BOOT_RAW = {22.2, 22.6, 22.9, 22.4, 22.5};
    private static final double[] MSPT_RAW = {0.200, 0.205, 0.210, 0.198, 0.207};

    @Test
    void identicalRunsPass() {
        PerfBudget budget = new PerfBudget("t", BOOT, BOOT, MSPT, MSPT);
        assertThat(budget.passed()).isTrue();
        assertThat(budget.failures()).isEmpty();
    }

    @Test
    void bootWithinTwoSecondsPassesAndBeyondFails() {
        assertThat(new PerfBudget("t", BOOT, shifted(BOOT_RAW, 1.9), MSPT, MSPT).passed()).isTrue();
        PerfBudget slow = new PerfBudget("t", BOOT, shifted(BOOT_RAW, 2.1), MSPT, MSPT);
        assertThat(slow.bootPassed()).isFalse();
        assertThat(slow.failures()).singleElement().asString().contains("boot");
    }

    @Test
    void aFasterErisBootAlwaysPasses() {
        assertThat(new PerfBudget("t", BOOT, shifted(BOOT_RAW, -5), MSPT, MSPT).passed()).isTrue();
    }

    @Test
    void msptShiftInsideNoisePasses() {
        // Noise here is t(df 4) = 2.776 times SE_diff, about 0.008 ms.
        PerfBudget budget = new PerfBudget("t", BOOT, BOOT, MSPT, shifted(MSPT_RAW, 0.005));
        assertThat(budget.tQuantile()).isEqualTo(2.776);
        assertThat(budget.msptNoise()).isBetween(0.007, 0.010);
        assertThat(budget.msptPassed()).isTrue();
        assertThat(new PerfBudget("t", BOOT, BOOT, MSPT, shifted(MSPT_RAW, 0.015)).msptPassed())
                .as("0.015 ms is beyond the noise of this sample; there is no absolute floor")
                .isFalse();
    }

    @Test
    void aQuietSampleIsHeldToOnePercentOfOfficial() {
        double[] quiet = {0.2000, 0.2001, 0.1999, 0.2000, 0.2001};
        Stats official = of(quiet);
        PerfBudget budget = new PerfBudget("t", BOOT, BOOT, official, official);
        assertThat(budget.msptAllowed())
                .isCloseTo(0.002, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(new PerfBudget("t", BOOT, BOOT, official, of(shiftedBy(quiet, 0.0015))).passed())
                .isTrue();
        assertThat(new PerfBudget("t", BOOT, BOOT, official, of(shiftedBy(quiet, 0.003))).passed())
                .isFalse();
    }

    @Test
    void theQuantileFollowsTheSmallerSample() {
        Stats three = of(0.2, 0.21, 0.19);
        assertThat(new PerfBudget("t", BOOT, BOOT, MSPT, three).tQuantile()).isEqualTo(4.303);
        assertThat(new PerfBudget("t", BOOT, BOOT, three, MSPT).tQuantile()).isEqualTo(4.303);
    }

    private static double[] shiftedBy(double[] values, double by) {
        return java.util.Arrays.stream(values).map(v -> v + by).toArray();
    }

    @Test
    void msptShiftBeyondNoiseFails() {
        PerfBudget budget = new PerfBudget("t", BOOT, BOOT, MSPT, shifted(MSPT_RAW, 0.2));
        assertThat(budget.msptPassed()).isFalse();
        assertThat(budget.failures()).singleElement().asString().contains("MSPT");
    }

    @Test
    void aNoisySampleWidensTheAllowance() {
        // A noisy official sample widens the allowance: the same shift passes there.
        double[] noisy = {0.30, 0.50, 0.20, 0.45, 0.25};
        Stats official = of(noisy);
        double allowance = new PerfBudget("t", BOOT, BOOT, official, official).msptAllowed();
        assertThat(allowance).isGreaterThan(0.05);
        assertThat(
                        new PerfBudget("t", BOOT, BOOT, official, shifted(noisy, allowance * 0.9))
                                .msptPassed())
                .isTrue();
        assertThat(
                        new PerfBudget("t", BOOT, BOOT, official, shifted(noisy, allowance * 1.5))
                                .msptPassed())
                .isFalse();
    }

    @Test
    void aModeratelyNoisyBootWidensTheAllowanceLikeMspt() {
        // sd about 1.4 s per mode: noise about 2.776 * sqrt(2 * 1.4^2 / 5) = 2.4 s.
        double[] raw = {20.0, 22.0, 24.0, 21.0, 23.0};
        PerfBudget same = new PerfBudget("t", of(raw), of(raw), MSPT, MSPT);
        assertThat(same.bootInconclusive()).isFalse();
        assertThat(same.bootAllowed()).isGreaterThan(2.0).isEqualTo(same.bootNoise());
        PerfBudget within =
                new PerfBudget("t", of(raw), shifted(raw, same.bootAllowed() * 0.9), MSPT, MSPT);
        assertThat(within.bootPassed()).isTrue();
        PerfBudget beyond =
                new PerfBudget("t", of(raw), shifted(raw, same.bootAllowed() * 1.2), MSPT, MSPT);
        assertThat(beyond.bootPassed()).isFalse();
        assertThat(beyond.failures()).singleElement().asString().contains("boot");
    }

    @Test
    void aTooNoisyBootIsNotJudgedEitherWay() {
        // The 2026-12-20 shape: a spread of about +/-10 s per mode.
        double[] noisy = {12.0, 35.0, 20.0, 41.0, 18.0};
        PerfBudget budget = new PerfBudget("t", of(noisy), shifted(noisy, 3.4), MSPT, MSPT);
        assertThat(budget.bootInconclusive()).isTrue();
        assertThat(budget.bootNoise()).isGreaterThan(PerfBudget.BOOT_MAX_NOISE_SECONDS);
        assertThat(budget.failures()).isEmpty();
        assertThat(budget.inconclusiveReasons())
                .singleElement()
                .asString()
                .contains("boot not judged")
                .contains("too noisy")
                .contains("+3.4 s");
        PerfBudget faster = new PerfBudget("t", of(noisy), shifted(noisy, -7.0), MSPT, MSPT);
        assertThat(faster.bootInconclusive()).isTrue();
        assertThat(faster.failures()).isEmpty();
        assertThat(budget.toMarkdown()).contains("NOT JUDGED");
        assertThat(budget.toJson()).contains("\"inconclusive\": true");
        // MSPT is still judged on its own.
        assertThat(
                        new PerfBudget("t", of(noisy), of(noisy), MSPT, shifted(MSPT_RAW, 0.2))
                                .failures())
                .singleElement()
                .asString()
                .contains("MSPT");
    }

    @Test
    void aQuietBootIsJudgedAndReportsNoReason() {
        assertThat(new PerfBudget("t", BOOT, BOOT, MSPT, MSPT).inconclusiveReasons()).isEmpty();
    }

    @Test
    void tooFewRunsAreRejected() {
        Stats single = of(1.0);
        assertThatThrownBy(() -> new PerfBudget("t", single, single, single, single))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least 3 runs");
    }

    @Test
    void writesJsonAndMarkdown(@TempDir Path dir) throws Exception {
        PerfBudget budget = new PerfBudget("stress set", BOOT, shifted(BOOT_RAW, 3), MSPT, MSPT);
        budget.write(dir, "perf-budget");
        String json = Files.readString(dir.resolve("perf-budget.json"));
        assertThat(json)
                .contains("\"passed\": false")
                .contains("\"deltaSeconds\": 3.000000")
                .contains("\"budgetSeconds\": 2.000000");
        assertThat(Files.readString(dir.resolve("perf-budget.md"))).contains("FAIL");
        assertThat(budget.bootDelta()).isGreaterThan(2.9);
    }
}
