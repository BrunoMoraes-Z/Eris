// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.benchmarks.AllocationGate.Measurement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** The decision logic of the nightly JMH gate, with injected measurements. */
class AllocationGateTest {

    /** A measurement for a label such as {@code HookPointBenchmark.guardedFire{subscribers=0}}. */
    private static Measurement m(String label, double bytes) {
        int brace = label.indexOf('{');
        String name = brace < 0 ? label : label.substring(0, brace);
        Map<String, String> params = new TreeMap<>();
        if (brace >= 0) {
            String[] pair = label.substring(brace + 1, label.length() - 1).split("=");
            params.put(pair[0], pair[1]);
        }
        return new Measurement("dev.brms.eris.benchmarks." + name, params, bytes);
    }

    /** Every expected benchmark at {@code bytes}, plus a healthy control. */
    private static List<Measurement> everything(double bytes) {
        List<Measurement> all = new ArrayList<>();
        AllocationGate.EXPECTED.forEach(label -> all.add(m(label, bytes)));
        all.add(m(AllocationGate.CONTROL, 16.0));
        return all;
    }

    private static List<Measurement> replacing(String label, double bytes) {
        List<Measurement> all = everything(0.0);
        all.removeIf(x -> x.label().equals(label));
        all.add(m(label, bytes));
        return all;
    }

    @Test
    void passesWhenIdlePathsAllocateNothingAndTheControlAllocates() {
        assertThat(AllocationGate.evaluate(everything(0.0))).isEmpty();
    }

    @Test
    void toleratesMeasurementNoise() {
        assertThat(AllocationGate.evaluate(everything(0.0004))).isEmpty();
    }

    @Test
    void failsWhenAnIdlePathAllocates() {
        assertThat(
                        AllocationGate.evaluate(
                                replacing(
                                        "HookPointBenchmark.guardedBuildAndFire{subscribers=0}",
                                        16.0)))
                .singleElement()
                .asString()
                .contains("guardedBuildAndFire")
                .contains("16.0000");
    }

    @Test
    void failsOnNaN() {
        assertThat(AllocationGate.evaluate(replacing("SchedulerBenchmark.idleTick", Double.NaN)))
                .singleElement()
                .asString()
                .contains("idleTick");
    }

    @Test
    void failsWhenAnExpectedBenchmarkIsMissing() {
        List<Measurement> all = everything(0.0);
        all.removeIf(x -> x.label().startsWith("EventBusBenchmark.post{"));
        assertThat(AllocationGate.evaluate(all))
                .singleElement()
                .asString()
                .contains("did not run")
                .contains("EventBusBenchmark.post{listeners=0}");
    }

    @Test
    void failsWhenAParameterVariantOutsideTheIdleConfigurationRuns() {
        List<Measurement> all = everything(0.0);
        all.add(m("HookPointBenchmark.guardedFire{subscribers=8}", 0.0));
        assertThat(AllocationGate.evaluate(all))
                .singleElement()
                .asString()
                .contains("unexpected benchmark");
    }

    @Test
    void failsWhenTheControlIsInvisible() {
        List<Measurement> all = everything(0.0);
        all.removeIf(x -> x.label().equals(AllocationGate.CONTROL));
        all.add(m(AllocationGate.CONTROL, 0.0));
        assertThat(AllocationGate.evaluate(all)).singleElement().asString().contains("blind");
    }

    @Test
    void failsWhenTheControlReportsNaN() {
        List<Measurement> all = everything(0.0);
        all.removeIf(x -> x.label().equals(AllocationGate.CONTROL));
        all.add(m(AllocationGate.CONTROL, Double.NaN));
        assertThat(AllocationGate.evaluate(all)).singleElement().asString().contains("blind");
    }

    @Test
    void failsWhenTheControlDidNotRun() {
        List<Measurement> all = everything(0.0);
        all.removeIf(x -> x.label().equals(AllocationGate.CONTROL));
        assertThat(AllocationGate.evaluate(all))
                .singleElement()
                .asString()
                .contains("control did not run");
    }
}
