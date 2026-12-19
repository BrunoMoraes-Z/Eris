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
 *   <li><b>Boot:</b> {@code mean(Eris) - mean(official) <= 2 s}.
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

    public boolean bootPassed() {
        return bootDelta() <= BOOT_BUDGET_SECONDS;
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
                            "boot: Eris is %.3f s slower than official (budget %.1f s)",
                            bootDelta(),
                            BOOT_BUDGET_SECONDS));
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
                        + "| Boot (s) | %s | %s | %+.3f | %.1f |%n"
                        + "| Idle MSPT (ms) | %s | %s | %+.4f | %.4f |%n",
                scenario,
                passed() ? "PASS" : "FAIL",
                officialBoot,
                erisBoot,
                bootDelta(),
                BOOT_BUDGET_SECONDS,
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
