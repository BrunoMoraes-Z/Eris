// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

/**
 * The nightly allocation gate (ARCHITECTURE section 10): runs the idle hot paths, that is every
 * path a server without plugins takes, under JMH's GC profiler and fails when any of them allocates
 * more than {@link #THRESHOLD_BYTES_PER_OP}. It also runs {@link AllocationControl}, which
 * allocates on purpose, and fails if that one does <em>not</em> show up, so a broken measurement
 * cannot pass silently.
 *
 * <p>Usage: {@code AllocationGate <report-dir>}; exit status 1 when the gate fails. Writes {@code
 * allocation-gate.json} and {@code allocation-gate.md} into the report directory.
 */
public final class AllocationGate {

    /**
     * Highest tolerated {@code gc.alloc.rate.norm}. The profiler divides the allocated bytes of the
     * whole measurement by the operation count, so JIT and harness noise on other threads is spread
     * over tens of millions of operations (observed: below 0.001 B/op). A real allocation is 16
     * B/op or more, three orders of magnitude above.
     */
    static final double THRESHOLD_BYTES_PER_OP = 0.01;

    /** The control must allocate at least this much to prove the measurement works. */
    static final double CONTROL_MINIMUM_BYTES_PER_OP = 8.0;

    private static final String PACKAGE_PREFIX = "dev.brms.eris.benchmarks.";

    /** The control's label. */
    static final String CONTROL = "AllocationControl.allocates";

    /**
     * Every idle benchmark the gate must have measured, by label (short name plus the parameters
     * that were pinned). A benchmark that is renamed, removed or silently not selected fails the
     * gate instead of shrinking it; one that appears without being listed fails too.
     */
    static final List<String> EXPECTED =
            List.of(
                    "HookPointBenchmark.hasSubscribers{subscribers=0}",
                    "HookPointBenchmark.guardedFire{subscribers=0}",
                    "HookPointBenchmark.guardedBuildAndFire{subscribers=0}",
                    "EventBusBenchmark.hasListeners{listeners=0}",
                    "EventBusBenchmark.post{listeners=0}",
                    "EventBusBenchmark.postByInstance{listeners=0}",
                    "FailureBoundaryBenchmark.invoke",
                    "FailureBoundaryBenchmark.invokeWithContextLoader",
                    "FailureBoundaryBenchmark.run",
                    "SchedulerBenchmark.idleTick",
                    // ADR-030: every case a server without plugins, or with a subscriber below
                    // the threshold, takes. aboveThreshold allocates by design and stays out.
                    "MoveHookBenchmark.baselineMove",
                    "MoveHookBenchmark.inactiveMove",
                    "MoveHookBenchmark.belowThreshold",
                    "MoveHookBenchmark.baselineTeleport",
                    "MoveHookBenchmark.inactiveTeleport");

    private static final String KEY_SUFFIX = "gc.alloc.rate.norm";

    private AllocationGate() {}

    /** One measured benchmark. */
    record Measurement(String benchmark, Map<String, String> params, double bytesPerOp) {
        String label() {
            String name =
                    benchmark.startsWith(PACKAGE_PREFIX)
                            ? benchmark.substring(PACKAGE_PREFIX.length())
                            : benchmark;
            return params.isEmpty() ? name : name + params;
        }
    }

    public static void main(String[] args) throws RunnerException, IOException {
        Path reportDir = Path.of(args.length > 0 ? args[0] : "build/reports/benchmarks");
        String shortName = "dev\\.brms\\.eris\\.benchmarks\\.";
        Options options =
                new OptionsBuilder()
                        .include(shortName + "HookPointBenchmark\\.(hasSubscribers|guard.*)")
                        .include(shortName + "EventBusBenchmark\\.(hasListeners|post.*)")
                        .include(shortName + "FailureBoundaryBenchmark\\..*")
                        .include(shortName + "SchedulerBenchmark\\.idleTick")
                        .include(
                                shortName
                                        + "MoveHookBenchmark\\.(baseline.*|inactive.*|belowThreshold)")
                        .include(shortName + "AllocationControl\\..*")
                        // The idle configuration: nobody subscribed, nobody listening.
                        // `subscribers` exists only
                        // on HookPointBenchmark and `listeners` only on EventBusBenchmark; EXPECTED
                        // requires the pinned value in each label, so a leak is caught.
                        .param("subscribers", "0")
                        .param("listeners", "0")
                        .addProfiler(GCProfiler.class)
                        .forks(1)
                        .warmupIterations(3)
                        .warmupTime(TimeValue.seconds(1))
                        .measurementIterations(3)
                        .measurementTime(TimeValue.seconds(1))
                        .shouldFailOnError(true)
                        .build();
        List<Measurement> measurements = new ArrayList<>();
        for (RunResult result : new Runner(options).run()) {
            double alloc = find(result);
            measurements.add(
                    new Measurement(result.getParams().getBenchmark(), paramsOf(result), alloc));
        }
        List<String> failures = evaluate(measurements);
        write(reportDir, measurements, failures);
        if (!failures.isEmpty()) {
            failures.forEach(f -> System.err.println("ALLOCATION GATE FAILED: " + f));
            System.exit(1);
        }
        System.out.println("Allocation gate passed: " + measurements.size() + " benchmarks.");
    }

    /** The gate decision, separated from JMH so it can be unit-tested. */
    static List<String> evaluate(List<Measurement> measurements) {
        List<String> failures = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Measurement m : measurements) {
            String label = m.label();
            seen.add(label);
            if (label.equals(CONTROL)) {
                if (!(m.bytesPerOp() >= CONTROL_MINIMUM_BYTES_PER_OP)) {
                    failures.add(
                            String.format(
                                    Locale.ROOT,
                                    "the allocating control reported only %s B/op: the"
                                            + " measurement is blind",
                                    m.bytesPerOp()));
                }
            } else if (!EXPECTED.contains(label)) {
                failures.add("unexpected benchmark in the gate run: " + label);
            } else if (!(m.bytesPerOp() <= THRESHOLD_BYTES_PER_OP)) {
                // Written so that NaN fails too.
                failures.add(
                        String.format(
                                Locale.ROOT,
                                "%s allocates %.4f B/op (limit %.2f)",
                                label,
                                m.bytesPerOp(),
                                THRESHOLD_BYTES_PER_OP));
            }
        }
        for (String expected : EXPECTED) {
            if (!seen.contains(expected)) {
                failures.add("expected benchmark did not run: " + expected);
            }
        }
        if (!seen.contains(CONTROL)) {
            failures.add("the allocating control did not run");
        }
        return failures;
    }

    // JMH declares getSecondaryResults() with the raw type Result.
    @SuppressWarnings("rawtypes")
    private static double find(RunResult result) {
        // The key is spelled "gc.alloc.rate.norm" in JMH 1.37 and carried a "." prefix in older
        // versions; match the suffix and list the keys when absent.
        for (var entry : result.getSecondaryResults().entrySet()) {
            if (entry.getKey().endsWith(KEY_SUFFIX)) {
                return entry.getValue().getScore();
            }
        }
        throw new IllegalStateException(
                "No "
                        + KEY_SUFFIX
                        + " result for "
                        + result.getParams().getBenchmark()
                        + "; keys: "
                        + result.getSecondaryResults().keySet());
    }

    private static Map<String, String> paramsOf(RunResult result) {
        Map<String, String> params = new java.util.TreeMap<>();
        for (String key : result.getParams().getParamsKeys()) {
            params.put(key, result.getParams().getParam(key));
        }
        return params;
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static void write(Path dir, List<Measurement> measurements, List<String> failures)
            throws IOException {
        Files.createDirectories(dir);
        StringBuilder json = new StringBuilder();
        json.append("{\n  \"thresholdBytesPerOp\": ")
                .append(THRESHOLD_BYTES_PER_OP)
                .append(",\n  \"passed\": ")
                .append(failures.isEmpty())
                .append(",\n  \"benchmarks\": [\n");
        StringBuilder md = new StringBuilder("# Allocation gate\n\n");
        md.append("Result: ").append(failures.isEmpty() ? "PASS" : "FAIL");
        md.append(" (limit ").append(THRESHOLD_BYTES_PER_OP).append(" B/op)\n\n");
        md.append("| Benchmark | B/op |\n|---|---|\n");
        for (int i = 0; i < measurements.size(); i++) {
            Measurement m = measurements.get(i);
            json.append("    {\"benchmark\": \"")
                    .append(escape(m.label()))
                    .append("\", \"bytesPerOp\": ")
                    .append(
                            Double.isFinite(m.bytesPerOp())
                                    ? String.format(Locale.ROOT, "%.6f", m.bytesPerOp())
                                    : "null")
                    .append(i + 1 < measurements.size() ? "},\n" : "}\n");
            md.append("| ")
                    .append(m.label())
                    .append(" | ")
                    .append(String.format(Locale.ROOT, "%.6f", m.bytesPerOp()))
                    .append(" |\n");
        }
        json.append("  ]\n}\n");
        failures.forEach(f -> md.append("\n- FAILED: ").append(f));
        Files.writeString(dir.resolve("allocation-gate.json"), json);
        Files.writeString(dir.resolve("allocation-gate.md"), md);
    }
}
