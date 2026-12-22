// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A failure a plugin can repeat at will is logged with its stack trace at most once per interval;
 * the next one says how many were left out. Thread safe.
 */
final class RateLimitedFailures {

    private static final long INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

    private final AtomicBoolean logged = new AtomicBoolean();
    private final AtomicLong last = new AtomicLong();
    private final AtomicLong suppressed = new AtomicLong();

    void report(ErisGameBridge bridge, String what, RuntimeException failure) {
        long now = System.nanoTime();
        long before = last.get();
        boolean first = logged.compareAndSet(false, true);
        if ((first || now - before >= INTERVAL_NANOS) && last.compareAndSet(before, now)) {
            long left = suppressed.getAndSet(0);
            bridge.logFailure(
                    left == 0 ? what : what + " (" + left + " similar failures not logged)",
                    failure);
        } else {
            suppressed.incrementAndGet();
        }
    }
}
