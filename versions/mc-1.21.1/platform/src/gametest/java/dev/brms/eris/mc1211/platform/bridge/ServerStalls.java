// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.MinecraftServer;

/**
 * For tests that read from another thread. Such a read gives up after the bound of {@link
 * ReadLimits} (ADR-022 Amendment F), and a test server on a loaded machine can still hold its
 * thread longer than that. A test may ask again after that answer, a limited number of times, and
 * only when the server thread stood still meanwhile: a read that gives up while the server ticked
 * was not served, which is a failure. The GameTest server does not wait between ticks, so a server
 * that keeps up runs far more ticks within the bound than these limits.
 */
final class ServerStalls {

    /** For a read of a loaded chunk, which costs the server thread next to nothing. */
    static final int STALLED_TICKS = 2;

    /** For a read that goes to disk, where a few ticks can pass around a stall. */
    static final int STALLED_LOAD_TICKS = 20;

    static final int RETRIES = 2;

    private ServerStalls() {}

    /**
     * Whether {@code failure} is the time limit, the server ran at most {@code maxTicks} since the
     * read was asked, and {@code retries} still allows another one, which this call counts.
     */
    static boolean excuse(
            Throwable failure,
            MinecraftServer server,
            int askedAtTick,
            int maxTicks,
            AtomicInteger retries) {
        Throwable cause =
                failure instanceof CompletionException && failure.getCause() != null
                        ? failure.getCause()
                        : failure;
        int ticks = server.getTickCount() - askedAtTick;
        boolean excused =
                cause instanceof IllegalStateException
                        && AsyncReads.TIMED_OUT.equals(cause.getMessage())
                        && ticks <= maxTicks
                        && retries.incrementAndGet() <= RETRIES;
        if (excused) {
            System.getLogger("eris-test")
                    .log(
                            System.Logger.Level.WARNING,
                            "A read gave up with the server at {0} ticks, asking again",
                            ticks);
        }
        return excused;
    }

    /**
     * Whether the server thread is inside a read from another thread right now. A read that gives
     * up then may be the cause of the stall itself, which is never an excuse.
     */
    static boolean servingARead(Thread serverThread) {
        for (StackTraceElement frame : serverThread.getStackTrace()) {
            if (frame.getClassName().equals(AsyncReads.class.getName())
                    && frame.getMethodName().equals("serve")) {
                return true;
            }
        }
        return false;
    }
}
