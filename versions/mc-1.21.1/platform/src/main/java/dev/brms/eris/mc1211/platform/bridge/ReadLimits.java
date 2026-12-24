// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.TimeUnit;

/**
 * How long a block read from another thread may wait (ADR-022 Amendment F).
 *
 * @param boundNanos the one deadline of a call: the permit, the queue and a chunk load
 * @param warnNanos how long a read waits before it logs a warning and goes on waiting
 */
record ReadLimits(long boundNanos, long warnNanos) {

    private static final long MIN_BOUND_MILLIS = 5_000;
    private static final long MAX_BOUND_MILLIS = 30_000;
    private static final long WARN_MILLIS = 5_000;

    /**
     * The limits under the watchdog's {@code max-tick-time}: half of it, between 5 and 30 seconds,
     * so that a server thread waiting for a reader is released before the watchdog ends the server.
     * A value of 0 or less means that no watchdog runs, and gives 30 seconds.
     */
    static ReadLimits of(long maxTickMillis) {
        long bound =
                maxTickMillis <= 0
                        ? MAX_BOUND_MILLIS
                        : Math.clamp(maxTickMillis / 2, MIN_BOUND_MILLIS, MAX_BOUND_MILLIS);
        return new ReadLimits(
                TimeUnit.MILLISECONDS.toNanos(bound), TimeUnit.MILLISECONDS.toNanos(WARN_MILLIS));
    }
}
