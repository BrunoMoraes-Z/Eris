// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.TickStats;

/**
 * Exponential moving averages of the tick duration over 1, 5 and 15 minutes. The game only keeps
 * the last 100 tick durations, so the longer windows are accumulated here, one sample per tick.
 * Written by the server thread, read by any thread (the fields are volatile). TPS is the target
 * rate capped by what the average tick duration allows: {@code min(rate, 1000 / mspt)}.
 */
final class TickAverages {

    private static final double[] WINDOW_SECONDS = {60, 300, 900};

    private volatile double ms1;
    private volatile double ms5;
    private volatile double ms15;
    private volatile double rate = 20;

    /** Starts every window at {@code initialMillis}, the mean of the recent ticks. */
    TickAverages(double initialMillis) {
        this.ms1 = initialMillis;
        this.ms5 = initialMillis;
        this.ms15 = initialMillis;
    }

    /** Adds one tick of {@code tickMillis} at the current target {@code tickRate}. */
    void record(double tickMillis, double tickRate) {
        this.rate = tickRate;
        ms1 = step(ms1, tickMillis, WINDOW_SECONDS[0] * tickRate);
        ms5 = step(ms5, tickMillis, WINDOW_SECONDS[1] * tickRate);
        ms15 = step(ms15, tickMillis, WINDOW_SECONDS[2] * tickRate);
    }

    /** The current values; {@code recentMspt} is the mean of the game's last 100 ticks. */
    TickStats stats(double recentMspt) {
        return new TickStats(tps(ms1), tps(ms5), tps(ms15), recentMspt);
    }

    private double tps(double averageMillis) {
        return averageMillis <= 0 ? rate : Math.min(rate, 1000.0 / averageMillis);
    }

    private static double step(double average, double sample, double windowTicks) {
        double alpha = 1.0 - Math.exp(-1.0 / windowTicks);
        return average + alpha * (sample - average);
    }
}
