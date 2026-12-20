// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import java.lang.management.ManagementFactory;
import java.util.function.IntSupplier;

/**
 * Measures the bytes the calling thread allocates per call, with {@code
 * com.sun.management.ThreadMXBean#getThreadAllocatedBytes}. This is the cheap, JMH-free twin of the
 * nightly {@code -prof gc} gate.
 *
 * <p>Public so a module that the CORE-profile benchmarks cannot import can still use it. The plan
 * for the reflection proxy of ADR-017 Amendment C (track C2, whose class lives in {@code
 * versions/mc-1.21.1/paper}): a test there takes this class as a test dependency and measures the
 * pass-through calls with {@link #bytesPerOpRounds}, in the shape of {@code
 * IdlePathsAllocationTest}: a name that needs no mapping through the redirected {@code forName} and
 * {@code getMethod} on a receiver with no mapping (for example {@code String.class}), with no index
 * published, and with an index published. The limit is the same (some round at or below 1 B/op),
 * plus the negative control. The nightly JMH twin needs a benchmark class in that module and a
 * dependency of {@code benchmarks} on it, which the CORE profile forbids until the architecture
 * owner decides.
 */
public final class AllocationMeter {

    /** Keeps results observable so the JIT cannot remove the measured calls. */
    private static volatile int sink;

    private AllocationMeter() {}

    /**
     * @param operation the call to measure; its result feeds a sink
     * @param warmup calls made before measuring, enough for C2 to compile the path
     * @param rounds how many separate measurements to take
     * @param measured calls per round
     * @return allocated bytes per call on this thread, one value per round
     */
    public static double[] bytesPerOpRounds(
            IntSupplier operation, int warmup, int rounds, int measured) {
        com.sun.management.ThreadMXBean threads =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        int acc = 0;
        for (int i = 0; i < warmup; i++) {
            acc += operation.getAsInt();
        }
        double[] result = new double[rounds];
        for (int r = 0; r < rounds; r++) {
            long before = threads.getThreadAllocatedBytes(thread);
            for (int i = 0; i < measured; i++) {
                acc += operation.getAsInt();
            }
            long after = threads.getThreadAllocatedBytes(thread);
            result[r] = (after - before) / (double) measured;
        }
        sink = acc;
        return result;
    }
}
