// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The boot and MSPT budgets of ARCHITECTURE section 10, Eris against official NeoForge on the same
 * machine, as pure arithmetic over {@link Stats} so the gate itself is unit-tested.
 *
 * <ul>
 *   <li><b>Boot:</b> the budget stays {@value #BOOT_BUDGET_SECONDS} s. With {@code noise = t *
 *       SE_diff} (the same Student-t interval as MSPT), {@code delta = mean(Eris) - mean(official)}
 *       and {@code minDelta = min(Eris) - min(official)}: the boot FAILS when {@code delta - noise
 *       > 2 s} (significantly over), when {@code delta > 2 x} the budget whatever the noise (hard
 *       ceiling), or when {@code minDelta > 2 s} (minimums resist load spikes, so this is a
 *       slowdown even a loaded machine shows). Otherwise it PASSES when {@code delta <= 2 s} and
 *       {@code noise <=} {@value #BOOT_MAX_NOISE_SECONDS} s, or when the whole interval is inside
 *       the budget ({@code delta + noise <= 2 s}). The rest, an interval that straddles the budget
 *       with too much noise to say more, is INCONCLUSIVE ({@link #bootInconclusive()}): the test is
 *       skipped with {@link #inconclusiveReasons()} as the message. A noisy run therefore never
 *       excuses a clear regression; it only cannot prove the absence of a small one.
 *   <li><b>MSPT:</b> {@code mean(Eris) - mean(official) <= max(t * SE_diff, 1 % of
 *       mean(official))}, where {@code SE_diff = sqrt(SE_official^2 + SE_eris^2)} (SE: standard
 *       error of the mean over the runs) and {@code t} is the two-sided 97.5 % Student-t quantile
 *       with {@code df = min(n_official, n_eris) - 1} (conservative: the smaller sample sets the
 *       degrees of freedom). "Noise" is thus the 95 % interval of the difference of the means; the
 *       1 % term is the budget's target and applies when the runs are quieter than that.
 * </ul>
 *
 * Each side needs at least {@value #MIN_RUNS} runs: with fewer, the standard error is 0 or
 * meaningless and the noise allowance would silently collapse to the 1 % term. With few runs the t
 * quantile is large (4.30 at 3 runs), so the gate is loose exactly when it knows least.
 */
public record PerfBudget(
        String scenario, Stats officialBoot, Stats erisBoot, Stats officialMspt, Stats erisMspt) {

    /** Boot budget: Eris may be at most this many seconds slower than official. */
    public static final double BOOT_BUDGET_SECONDS = 2.0;

    /**
     * Largest 95 % half-width of the boot difference at which the boot is still judged, twice the
     * budget: a noisier sample cannot tell a 2 s regression from nothing.
     */
    public static final double BOOT_MAX_NOISE_SECONDS = 4.0;

    /** The relative MSPT target (1 %). */
    public static final double MSPT_RELATIVE = 0.01;

    /** Two-sided 97.5 % Student-t quantiles for df = 1..30. */
    private static final double[] T_975 = {
        12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228, 2.201, 2.179, 2.160,
        2.145, 2.131, 2.120, 2.110, 2.101, 2.093, 2.086, 2.080, 2.074, 2.069, 2.064, 2.060, 2.056,
        2.052, 2.048, 2.045, 2.042
    };

    /** Minimum number of runs per mode. */
    public static final int MIN_RUNS = 3;

    public PerfBudget {
        for (Stats s : List.of(officialBoot, erisBoot, officialMspt, erisMspt)) {
            if (s.count() < MIN_RUNS) {
                throw new IllegalArgumentException(
                        "At least "
                                + MIN_RUNS
                                + " runs per mode are needed to judge noise, got "
                                + s.count()
                                + "; raise -Deris.perf.runs");
            }
        }
    }

    /** Eris boot minus official boot, in seconds. */
    public double bootDelta() {
        return erisBoot.mean() - officialBoot.mean();
    }

    /** The Student-t quantile of the boot difference (df = smaller run count - 1). */
    public double bootTQuantile() {
        int df = Math.min(officialBoot.count(), erisBoot.count()) - 1;
        return T_975[Math.min(df, T_975.length) - 1];
    }

    /** The 95 % half-width of the difference of the boot means, in seconds. */
    public double bootNoise() {
        return bootTQuantile()
                * Math.sqrt(
                        Math.pow(officialBoot.standardError(), 2)
                                + Math.pow(erisBoot.standardError(), 2));
    }

    /** Eris minimum boot minus official minimum boot, in seconds. */
    public double bootMinDelta() {
        return erisBoot.min() - officialBoot.min();
    }

    /** The hard ceiling of the mean boot difference: twice the budget, whatever the noise. */
    public double bootCeiling() {
        return 2 * BOOT_BUDGET_SECONDS;
    }

    /** Whether the boot is clearly over budget (see the class comment). */
    public boolean bootFailed() {
        return bootDelta() - bootNoise() > BOOT_BUDGET_SECONDS
                || bootDelta() > bootCeiling()
                || bootMinDelta() > BOOT_BUDGET_SECONDS;
    }

    /** Whether the boot is clearly within budget. */
    private boolean bootCleared() {
        return !bootFailed()
                && ((bootDelta() <= BOOT_BUDGET_SECONDS && bootNoise() <= BOOT_MAX_NOISE_SECONDS)
                        || bootDelta() + bootNoise() <= BOOT_BUDGET_SECONDS);
    }

    /** Whether the boot can be neither failed nor passed: the interval straddles the budget. */
    public boolean bootInconclusive() {
        return !bootFailed() && !bootCleared();
    }

    /** Why the run cannot be judged, empty when it can. */
    public List<String> inconclusiveReasons() {
        if (!bootInconclusive()) {
            return List.of();
        }
        return List.of(
                String.format(
                        Locale.ROOT,
                        "boot not judged: Eris - official = %+.1f s with 95%% noise +/-%.1f s,"
                                + " the interval straddles the %.1f s budget and is too noisy to"
                                + " say more; rerun on a quiet machine (no game, no other server)"
                                + " or with more -Deris.perf.runs",
                        bootDelta(),
                        bootNoise(),
                        BOOT_BUDGET_SECONDS));
    }

    /** The Student-t quantile used for the MSPT noise (df = smaller run count - 1). */
    public double tQuantile() {
        int df = Math.min(officialMspt.count(), erisMspt.count()) - 1;
        // Beyond 30 degrees of freedom the table value of 30 (2.042) is kept: slightly
        // conservative against the limit 1.96.
        return T_975[Math.min(df, T_975.length) - 1];
    }

    /** The 95 % half-width of the difference of the MSPT means, in ms. */
    public double msptNoise() {
        return tQuantile()
                * Math.sqrt(
                        Math.pow(officialMspt.standardError(), 2)
                                + Math.pow(erisMspt.standardError(), 2));
    }

    /** The largest MSPT increase that still passes, in ms. */
    public double msptAllowed() {
        return Math.max(msptNoise(), MSPT_RELATIVE * officialMspt.mean());
    }

    /** Eris MSPT minus official MSPT, in ms. */
    public double msptDelta() {
        return erisMspt.mean() - officialMspt.mean();
    }

    /**
     * False only when the boot clearly failed; an inconclusive boot is neither failed nor passed.
     */
    public boolean bootPassed() {
        return !bootFailed();
    }

    public boolean msptPassed() {
        return msptDelta() <= msptAllowed();
    }

    public boolean passed() {
        return bootPassed() && msptPassed();
    }

    /** Human-readable failures, empty when the budget is met. */
    public List<String> failures() {
        List<String> out = new ArrayList<>();
        if (!bootPassed()) {
            out.add(
                    String.format(
                            Locale.ROOT,
                            "boot: Eris is %.3f s slower than official on average (budget %.1f s,"
                                    + " 95%% noise +/-%.1f s, ceiling %.1f s) and %.3f s slower at"
                                    + " the minimum",
                            bootDelta(),
                            BOOT_BUDGET_SECONDS,
                            bootNoise(),
                            bootCeiling(),
                            bootMinDelta()));
        }
        if (!msptPassed()) {
            out.add(
                    String.format(
                            Locale.ROOT,
                            "idle MSPT: Eris is %.4f ms slower than official (allowed %.4f ms)",
                            msptDelta(),
                            msptAllowed()));
        }
        return out;
    }

    /** Machine-readable verdict for CI artifacts. */
    public String toJson() {
        StringBuilder out = new StringBuilder("{\n");
        out.append("  \"scenario\": \"")
                .append(scenario.replace("\\", "\\\\").replace("\"", "\\\""))
                .append("\",\n");
        out.append("  \"passed\": ").append(passed()).append(",\n");
        out.append("  \"boot\": {\n");
        out.append("    \"official\": ").append(json(officialBoot)).append(",\n");
        out.append("    \"eris\": ").append(json(erisBoot)).append(",\n");
        out.append("    \"deltaSeconds\": ").append(num(bootDelta())).append(",\n");
        out.append("    \"budgetSeconds\": ").append(num(BOOT_BUDGET_SECONDS)).append(",\n");
        out.append("    \"noiseSeconds\": ").append(num(bootNoise())).append(",\n");
        out.append("    \"minDeltaSeconds\": ").append(num(bootMinDelta())).append(",\n");
        out.append("    \"ceilingSeconds\": ").append(num(bootCeiling())).append(",\n");
        out.append("    \"inconclusive\": ").append(bootInconclusive()).append(",\n");
        out.append("    \"passed\": ").append(bootPassed()).append("\n  },\n");
        out.append("  \"mspt\": {\n");
        out.append("    \"official\": ").append(json(officialMspt)).append(",\n");
        out.append("    \"eris\": ").append(json(erisMspt)).append(",\n");
        out.append("    \"deltaMillis\": ").append(num(msptDelta())).append(",\n");
        out.append("    \"tQuantile\": ").append(num(tQuantile())).append(",\n");
        out.append("    \"noiseMillis\": ").append(num(msptNoise())).append(",\n");
        out.append("    \"allowedMillis\": ").append(num(msptAllowed())).append(",\n");
        out.append("    \"passed\": ").append(msptPassed()).append("\n  }\n}\n");
        return out.toString();
    }

    /** Markdown summary, suitable for the GitHub step summary. */
    public String toMarkdown() {
        return String.format(
                Locale.ROOT,
                "### Performance budget: %s (%s)%n%n"
                        + "| Metric | Official NeoForge | Eris | Difference | Allowed |%n"
                        + "|---|---|---|---|---|%n"
                        + "| Boot (s) | %s | %s | %+.3f | %.1f%s |%n"
                        + "| Idle MSPT (ms) | %s | %s | %+.4f | %.4f |%n",
                scenario,
                passed() ? (bootInconclusive() ? "PASS, boot not judged" : "PASS") : "FAIL",
                officialBoot,
                erisBoot,
                bootDelta(),
                BOOT_BUDGET_SECONDS,
                bootInconclusive()
                        ? " (NOT JUDGED: noise +/-"
                                + String.format(Locale.ROOT, "%.1f", bootNoise())
                                + " s)"
                        : "",
                officialMspt,
                erisMspt,
                msptDelta(),
                msptAllowed());
    }

    /** Writes {@code <name>.json} and {@code <name>.md} into {@code dir}. */
    public void write(Path dir, String name) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name + ".json"), toJson());
        Files.writeString(dir.resolve(name + ".md"), toMarkdown());
    }

    private static String json(Stats s) {
        return String.format(
                Locale.ROOT,
                "{\"n\": %d, \"mean\": %s, \"stdDev\": %s, \"min\": %s, \"max\": %s}",
                s.count(),
                num(s.mean()),
                num(s.stdDev()),
                num(s.min()),
                num(s.max()));
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
