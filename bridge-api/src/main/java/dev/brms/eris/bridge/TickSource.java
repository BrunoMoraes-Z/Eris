// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The server tick, as seen by the plugin runtime. The platform calls every subscribed task once per
 * server tick on the main thread, at the point where Paper runs its scheduler heartbeat (start of
 * the tick).
 */
public interface TickSource {

    /**
     * Subscribes {@code onTick}, called once per server tick on the main thread. The task must not
     * throw; the caller owns its own failure handling.
     */
    @AnyThread
    Subscription subscribe(Runnable onTick);

    /** The number of ticks the server has run so far. Monotonic. */
    @AnyThread
    long currentTick();

    /** Whether the calling thread is the server main thread. */
    @AnyThread
    boolean isMainThread();
}
