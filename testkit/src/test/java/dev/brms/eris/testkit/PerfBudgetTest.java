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
    void aModeratelyNoisyBootWithinTheBudgetPassesAndOverItIsNotExcusedByNoise() {
        // sd about 1.6 s per mode: noise about 2.8 s, below the 4 s limit.
        double[] raw = {20.0, 22.5, 24.0, 21.0, 23.5};
        PerfBudget within = new PerfBudget("t", of(raw), shifted(raw, 1.5), MSPT, MSPT);
        assertThat(within.bootNoise()).isBetween(2.0, PerfBudget.BOOT_MAX_NOISE_SECONDS);
        assertThat(within.bootPassed()).isTrue();
        assertThat(within.bootInconclusive()).isFalse();
        // 2.5 s slower in every run is above the budget: the minimums, which resist noise, fail it
        // although the noise interval still reaches 2 s.
        PerfBudget over = new PerfBudget("t", of(raw), shifted(raw, 2.5), MSPT, MSPT);
        assertThat(over.bootDelta() - over.bootNoise()).isLessThan(2.0);
        assertThat(over.bootFailed()).isTrue();
    }

    @Test
    void theLowerBoundRuleFailsABootThatIsSignificantlyOverBudget() {
        // Quiet runs, sd about 0.26 s: 2.6 s slower has a lower bound above 2 s.
        PerfBudget slow = new PerfBudget("t", BOOT, shifted(BOOT_RAW, 2.6), MSPT, MSPT);
        assertThat(slow.bootDelta() - slow.bootNoise()).isGreaterThan(2.0);
        assertThat(slow.bootFailed()).isTrue();
        assertThat(slow.failures()).singleElement().asString().contains("boot");
    }

    @Test
    void aNoisyRunDoesNotExcuseAClearRegression() {
        // The 2026-12-20 shape, a spread of about +/-10 s per mode, with Eris 6 s slower: the
        // interval straddles the budget, but the mean is above the 4 s ceiling and the minimums
        // are 6 s apart.
        double[] noisy = {12.0, 35.0, 20.0, 41.0, 18.0};
        PerfBudget budget = new PerfBudget("t", of(noisy), shifted(noisy, 6.0), MSPT, MSPT);
        assertThat(budget.bootNoise()).isGreaterThan(PerfBudget.BOOT_MAX_NOISE_SECONDS);
        assertThat(budget.bootFailed()).isTrue();
        assertThat(budget.bootInconclusive()).isFalse();
        assertThat(budget.failures()).singleElement().asString().contains("boot");
    }

    @Test
    void theHardCeilingFailsWhateverTheNoise() {
        // Eris is 4.5 s slower on average but one lucky fast Eris run keeps the minimums close.
        double[] official = {12.0, 35.0, 20.0, 41.0, 18.0};
        double[] eris = {12.0, 44.5, 24.5, 45.5, 22.5};
        PerfBudget budget = new PerfBudget("t", of(official), of(eris), MSPT, MSPT);
        assertThat(budget.bootMinDelta()).isLessThan(PerfBudget.BOOT_BUDGET_SECONDS);
        assertThat(budget.bootDelta()).isGreaterThan(budget.bootCeiling());
        assertThat(budget.bootDelta() - budget.bootNoise()).isLessThan(2.0);
        assertThat(budget.bootFailed()).isTrue();
    }

    @Test
    void theMinimumsCatchASlowdownThatTheMeansHide() {
        // Eris never boots faster than 3 s above the best official boot; the mean difference is
        // only 3 s (under the ceiling) and the noise is large.
        double[] official = {12.0, 35.0, 20.0, 41.0, 18.0};
        double[] eris = {15.0, 38.0, 23.0, 44.0, 21.0};
        PerfBudget budget = new PerfBudget("t", of(official), of(eris), MSPT, MSPT);
        assertThat(budget.bootMinDelta()).isEqualTo(3.0);
        assertThat(budget.bootFailed()).isTrue();
    }

    @Test
    void aNoisyBootThatStraddlesTheBudgetIsNotJudgedEitherWay() {
        // Same spread, Eris 1 s slower at the mean but one run in each set landing the other
        // way: neither failing bound is crossed and the noise exceeds the limit.
        double[] official = {12.0, 35.0, 20.0, 41.0, 18.0};
        double[] eris = {11.0, 36.5, 21.0, 42.5, 19.0};
        PerfBudget budget = new PerfBudget("t", of(official), of(eris), MSPT, MSPT);
        assertThat(budget.bootNoise()).isGreaterThan(PerfBudget.BOOT_MAX_NOISE_SECONDS);
        assertThat(budget.bootFailed()).isFalse();
        assertThat(budget.bootInconclusive()).isTrue();
        assertThat(budget.failures()).isEmpty();
        assertThat(budget.inconclusiveReasons())
                .singleElement()
                .asString()
                .contains("boot not judged")
                .contains("straddles");
        assertThat(budget.toMarkdown()).contains("NOT JUDGED");
        assertThat(budget.toJson()).contains("\"inconclusive\": true");
        // A faster Eris on a noisy machine whose interval is inside the budget is a pass.
        PerfBudget faster = new PerfBudget("t", of(official), shifted(official, -30.0), MSPT, MSPT);
        assertThat(faster.bootInconclusive()).isFalse();
        assertThat(faster.bootPassed()).isTrue();
        // MSPT is still judged on its own.
        assertThat(
                        new PerfBudget(
                                        "t",
                                        of(official),
                                        of(official),
                                        MSPT,
                                        shifted(MSPT_RAW, 0.2))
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
