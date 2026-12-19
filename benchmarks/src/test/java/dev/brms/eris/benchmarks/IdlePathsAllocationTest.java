// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;

/**
 * Cheap allocation gate that runs with {@code check}: every path of a server without plugins must
 * allocate nothing (ARCHITECTURE section 10). It drives the same benchmark classes as the JMH run,
 * so the two cannot drift apart.
 *
 * <p>Robustness: a path is measured in {@link #ROUNDS} rounds after a long warm-up, and fails only
 * when <em>every</em> round exceeds {@link #LIMIT} B/op, so a stray allocation (a JIT
 * deoptimisation or a safepoint on the test thread) in one round cannot fail the build, while a
 * real regression (an allocation per call, at least 16 B/op) fails all of them. The failure message
 * lists every round. The strict 0.01 B/op limit lives in the nightly JMH gate, which divides by
 * tens of millions of calls.
 */
class IdlePathsAllocationTest {

    private static final double LIMIT = 1.0;
    private static final int WARMUP = 10_000_000;
    private static final int ROUNDS = 5;
    private static final int MEASURED = 1_000_000;

    @Test
    void hookGuardAllocatesNothingWithoutSubscribers() {
        HookPointBenchmark hook = new HookPointBenchmark();
        hook.subscribers = 0;
        hook.setUp();
        assertIdle("hasSubscribers", () -> hook.hasSubscribers() ? 1 : 0);
        assertIdle("guardedFire", hook::guardedFire);
        assertIdle("guardedBuildAndFire", hook::guardedBuildAndFire);
    }

    @Test
    void eventBusAllocatesNothingWithoutListeners() {
        EventBusBenchmark bus = new EventBusBenchmark();
        bus.listeners = 0;
        bus.setUp();
        assertIdle("hasListeners", () -> bus.hasListeners() ? 1 : 0);
        assertIdle("post", bus::post);
        assertIdle("postByInstance", bus::postByInstance);
    }

    @Test
    void failureBoundarySuccessPathAllocatesNothing() {
        FailureBoundaryBenchmark boundary = new FailureBoundaryBenchmark();
        boundary.setUp();
        assertIdle("invoke", () -> boundary.invoke() ? 1 : 0);
        assertIdle("invokeWithContextLoader", () -> boundary.invokeWithContextLoader() ? 1 : 0);
        assertIdle("run", () -> boundary.run() ? 1 : 0);
    }

    @Test
    void idleSchedulerTickAllocatesNothing() {
        SchedulerBenchmark scheduler = new SchedulerBenchmark();
        scheduler.setUp();
        try {
            assertIdle(
                    "idleTick",
                    () -> {
                        scheduler.idleTick();
                        return 1;
                    });
        } finally {
            scheduler.tearDown();
        }
    }

    /**
     * Negative control: a regression that builds an event for every call must be caught. Without
     * this test a broken meter (always 0) would let every other test in this class pass.
     */
    @Test
    void theMeterSeesAnAllocatingPath() {
        AllocationControl control = new AllocationControl();
        double[] rounds =
                AllocationMeter.bytesPerOpRounds(
                        () -> control.allocates().value(), WARMUP, ROUNDS, MEASURED);
        assertThat(Arrays.stream(rounds).min().orElseThrow())
                .as("control B/op, smallest of the rounds %s", Arrays.toString(rounds))
                .isGreaterThanOrEqualTo(16.0);
    }

    private static void assertIdle(String name, IntSupplier operation) {
        double[] rounds = AllocationMeter.bytesPerOpRounds(operation, WARMUP, ROUNDS, MEASURED);
        boolean someRoundClean = Arrays.stream(rounds).anyMatch(b -> b <= LIMIT);
        assertThat(someRoundClean)
                .as(
                        "%s: allocated bytes per call in each of %d rounds (limit %s): %s",
                        name, ROUNDS, LIMIT, Arrays.toString(rounds))
                .isTrue();
    }
}
