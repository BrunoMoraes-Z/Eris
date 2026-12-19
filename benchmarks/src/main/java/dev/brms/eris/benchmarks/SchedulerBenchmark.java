// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/**
 * The scheduler's per-server-tick work, the one piece of the plugin runtime that runs every tick
 * even when no plugin does anything. The tick source here hands the scheduler's tick task back to
 * the benchmark, which calls it directly.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class SchedulerBenchmark {

    private Runnable tick;
    private Scheduler idle;
    private Runnable busyTick;
    private Scheduler busy;

    @Setup
    public void setUp() {
        idle = new Scheduler(source(task -> tick = task), 1, 1, System.getLogger("bench"));
        busy = new Scheduler(source(task -> busyTick = task), 1, 1, System.getLogger("bench"));
        FailureBoundary owner =
                FailureBoundary.withDefaults("bench", System.getLogger("bench"), b -> {});
        // A repeating task that is due on every tick: the cost of a plugin that runs each tick.
        busy.runTaskTimer(owner, 1, 1, () -> {});
    }

    @TearDown
    public void tearDown() {
        idle.close();
        busy.close();
    }

    /** One server tick with no scheduled tasks: one lock, nothing else. */
    @Benchmark
    public void idleTick() {
        tick.run();
    }

    /** One server tick with a single repeating task due. */
    @Benchmark
    public void repeatingTaskTick() {
        busyTick.run();
    }

    private static TickSource source(java.util.function.Consumer<Runnable> capture) {
        return new TickSource() {
            @Override
            public Subscription subscribe(Runnable onTick) {
                capture.accept(onTick);
                return () -> {};
            }

            @Override
            public long currentTick() {
                return 0;
            }

            @Override
            public boolean isMainThread() {
                return true;
            }
        };
    }
}
