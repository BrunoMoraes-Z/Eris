// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Work that the bridge only accepts on the main thread (permission node registration, cache
 * invalidation) but that plugins may trigger from any thread. On the main thread it runs at once;
 * elsewhere it waits for the next tick, where {@link #drain()} runs it.
 */
final class MainQueue {

    private final BooleanSupplier onMainThread;
    private final Logger logger;
    private final Queue<Runnable> pending = new ConcurrentLinkedQueue<>();

    MainQueue(BooleanSupplier onMainThread, Logger logger) {
        this.onMainThread = onMainThread;
        this.logger = logger;
    }

    /** Runs {@code task} now when called on the main thread, otherwise on the next tick. */
    void execute(Runnable task) {
        if (onMainThread.getAsBoolean()) {
            task.run();
        } else {
            pending.add(task);
        }
    }

    /** Runs everything queued so far; called once per tick on the main thread. */
    void drain() {
        Runnable task;
        while ((task = pending.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "A deferred main-thread task failed", e);
            }
        }
    }
}
