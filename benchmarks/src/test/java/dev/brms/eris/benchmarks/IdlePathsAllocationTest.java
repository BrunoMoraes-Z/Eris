// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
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

    /** ADR-030: the move hook off, or on with the packet below the threshold, allocates nothing. */
    @Test
    void moveHookAllocatesNothingBelowTheThreshold() {
        MoveHookBenchmark move = new MoveHookBenchmark();
        move.setUp();
        try {
            assertIdle("baselineMove", () -> (int) move.baselineMove());
            assertIdle("inactiveMove", () -> (int) move.inactiveMove());
            assertIdle("belowThreshold", () -> (int) move.belowThreshold());
            assertIdle("baselineTeleport", () -> (int) move.baselineTeleport());
            assertIdle("inactiveTeleport", () -> (int) move.inactiveTeleport());
        } finally {
            move.tearDown();
        }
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
     * The reflection index (ADR-017 Amendment C): a lookup whose name no table knows, and a lookup
     * on a receiver with no game supertype, allocate nothing; a known method name builds its key,
     * which is the negative control of this test.
     */
    @Test
    void reflectionIndexPassThroughAllocatesNothing() throws Exception {
        String text =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\tjava/util/ArrayList\tspigot/List\n"
                        + "\tf\tI\tsize\ts\n"
                        + "\tm\t(I)Ljava/lang/Object;\tget\tg\n";
        ReflectionIndex index =
                ReflectionIndex.of(
                        TinyMappings.read(
                                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
        Class<?>[] none = new Class<?>[0];
        Class<?>[] one = {int.class};
        assertIdle(
                "unknown field", () -> index.view(java.util.ArrayList.class).field("zz").length());
        assertIdle("known field", () -> index.view(java.util.ArrayList.class).field("s").length());
        assertIdle(
                "unknown method",
                () -> index.view(java.util.ArrayList.class).method("zz", one).length());
        assertIdle("game-free receiver", () -> index.view(String.class).method("g", one).length());
        assertIdle("class name", () -> index.mojangClassName("com.example.X") == null ? 0 : 1);
        double[] control =
                AllocationMeter.bytesPerOpRounds(
                        () -> index.view(java.util.ArrayList.class).method("g", one).length(),
                        WARMUP,
                        ROUNDS,
                        MEASURED);
        assertThat(Arrays.stream(control).min().orElseThrow())
                .as(
                        "control: a known method name builds its key, rounds %s",
                        Arrays.toString(control))
                .isGreaterThanOrEqualTo(16.0);
        assertThat(none).isEmpty();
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
