// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * The success path of every call into plugin code. The class Javadoc of {@link FailureBoundary}
 * claims it allocates nothing; the allocation gate holds it to that.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class FailureBoundaryBenchmark {

    private static final BenchEvent EVENT = new BenchEvent(1);

    private FailureBoundary boundary;
    private FailureBoundary boundaryWithLoader;
    private int counter;
    private final Runnable task = () -> counter++;

    @Setup
    public void setUp() {
        boundary = FailureBoundary.withDefaults("bench", System.getLogger("bench"), b -> {});
        boundaryWithLoader =
                FailureBoundary.withDefaults("bench-loader", System.getLogger("bench"), b -> {});
        boundaryWithLoader.contextLoader(FailureBoundaryBenchmark.class.getClassLoader());
    }

    /** An event handler call, no context class loader switch. */
    @Benchmark
    public boolean invoke() {
        return boundary.invoke(event -> counter++, EVENT);
    }

    /** An event handler call with the plugin context class loader installed (ADR-007). */
    @Benchmark
    public boolean invokeWithContextLoader() {
        return boundaryWithLoader.invoke(event -> counter++, EVENT);
    }

    /** A task or callback call. */
    @Benchmark
    public boolean run() {
        return boundary.run(task);
    }
}
