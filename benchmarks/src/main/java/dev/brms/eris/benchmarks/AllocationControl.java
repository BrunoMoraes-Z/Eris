// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

/**
 * A deliberately allocating benchmark. The allocation gate runs it with the others and requires it
 * to report a positive allocation rate, which proves on every run that the measurement can see
 * allocations at all (a gate that cannot fail is worthless).
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class AllocationControl {

    /** Stored into a field so that escape analysis cannot remove the allocation. */
    private BenchEvent escaped;

    private int next;

    @Benchmark
    public BenchEvent allocates() {
        escaped = new BenchEvent(next++);
        return escaped;
    }
}
