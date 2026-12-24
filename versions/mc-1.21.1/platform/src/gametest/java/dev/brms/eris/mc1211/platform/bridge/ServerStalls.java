// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.CompletionException;
import net.minecraft.server.MinecraftServer;

/**
 * For tests that read from another thread. Such a read gives up after five seconds (ADR-022), and a
 * test server on a loaded machine can hold its thread longer than that, for example in a full save
 * of the world. A test asks again after that answer, and only after it: a read that gives up while
 * the server kept ticking was not served, which is a failure.
 */
final class ServerStalls {

    /** What a server that keeps up runs in the five seconds: 20 ticks a second. */
    private static final int HEALTHY_TICKS = 100;

    private ServerStalls() {}

    /** Whether {@code failure} is the time limit and the server thread was too slow to meet it. */
    static boolean excuse(Throwable failure, MinecraftServer server, int askedAtTick) {
        Throwable cause =
                failure instanceof CompletionException && failure.getCause() != null
                        ? failure.getCause()
                        : failure;
        int ticks = server.getTickCount() - askedAtTick;
        boolean excused =
                cause instanceof IllegalStateException
                        && "Asynchronous block read timed out".equals(cause.getMessage())
                        && ticks < HEALTHY_TICKS;
        if (excused) {
            System.getLogger("eris-test")
                    .log(
                            System.Logger.Level.WARNING,
                            "A read gave up with the server at {0} ticks, asking again",
                            ticks);
        }
        return excused;
    }
}
