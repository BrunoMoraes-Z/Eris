// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.event.EventBus;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * The dispatch path behind {@code PluginManager#callEvent}: a {@link ClassValue} lookup, then each
 * registration through its plugin's {@link FailureBoundary}. The Paper binding adds a registration
 * class lookup and a thread check around {@code post}; those are in the paper module and are not
 * measured here (this module must not depend on the Paper API).
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class EventBusBenchmark {

    private static final BenchEvent EVENT = new BenchEvent(1);

    /** How many listeners are registered for the event type. */
    @Param({"0", "1", "8"})
    public int listeners;

    private EventBus bus;
    private int counter;

    @Setup
    public void setUp() {
        bus = new EventBus(event -> false);
        FailureBoundary boundary =
                FailureBoundary.withDefaults("bench", System.getLogger("bench"), b -> {});
        for (int i = 0; i < listeners; i++) {
            bus.register(
                    BenchEvent.class,
                    this,
                    0,
                    false,
                    boundary,
                    event -> counter += ((BenchEvent) event).value());
        }
    }

    /** What a hook calls before building an event. */
    @Benchmark
    public boolean hasListeners() {
        return bus.hasListeners(BenchEvent.class);
    }

    /** Dispatch by registration class, the path {@code callEvent} takes. */
    @Benchmark
    public int post() {
        bus.post(BenchEvent.class, EVENT);
        return counter;
    }

    /** Dispatch resolving the class from the instance. */
    @Benchmark
    public int postByInstance() {
        bus.post(EVENT);
        return counter;
    }
}
