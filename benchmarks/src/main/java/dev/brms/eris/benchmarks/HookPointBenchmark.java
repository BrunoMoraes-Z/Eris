// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Subscription;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/**
 * The platform call-site pattern of {@link SimpleHookPoint}: {@code if (hook.hasSubscribers()) {
 * build the event; hook.fire(event); }}. With {@code subscribers = 0} (a server without plugins)
 * every method must allocate 0 B/op; the allocation gate checks it.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class HookPointBenchmark {

    private static final BenchEvent PREBUILT = new BenchEvent(1);

    /** How many handlers are subscribed. */
    @Param({"0", "1", "8"})
    public int subscribers;

    private SimpleHookPoint<BenchEvent> hook;
    private final List<Subscription> subscriptions = new ArrayList<>();
    private int counter;
    private int next;

    @Setup
    public void setUp() {
        hook = new SimpleHookPoint<>("bench", System.getLogger("bench"));
        for (int i = 0; i < subscribers; i++) {
            subscriptions.add(hook.subscribe(event -> counter += event.value()));
        }
    }

    @TearDown
    public void tearDown() {
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
    }

    /** The volatile read every hook costs on a server without plugins. */
    @Benchmark
    public boolean hasSubscribers() {
        return hook.hasSubscribers();
    }

    /** Guarded fire of an event that already exists. */
    @Benchmark
    public int guardedFire() {
        if (hook.hasSubscribers()) {
            hook.fire(PREBUILT);
        }
        return counter;
    }

    /**
     * The real platform pattern: the event is only built behind the guard. Allocates the event (and
     * only the event) when there are subscribers.
     */
    @Benchmark
    public int guardedBuildAndFire() {
        if (hook.hasSubscribers()) {
            hook.fire(new BenchEvent(next++));
        }
        return counter;
    }
}
