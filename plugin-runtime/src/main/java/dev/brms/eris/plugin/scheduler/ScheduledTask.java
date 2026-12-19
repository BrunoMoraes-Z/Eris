// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.scheduler;

import dev.brms.eris.plugin.boundary.FailureBoundary;

/** A handle to a scheduled sync or async task. */
public final class ScheduledTask {

    private final int id;
    private final FailureBoundary owner;
    private final Runnable body;
    private final boolean async;
    private final long period;
    private volatile boolean cancelled;
    private long nextRun;
    private long sequence;

    ScheduledTask(int id, FailureBoundary owner, Runnable body, boolean async, long period) {
        this.id = id;
        this.owner = owner;
        this.body = body;
        this.async = async;
        this.period = period;
    }

    public int id() {
        return id;
    }

    /** The failure boundary of the plugin that scheduled the task. */
    public FailureBoundary owner() {
        return owner;
    }

    public boolean isAsync() {
        return async;
    }

    /** Ticks between runs, or 0 for a one-shot task. */
    public long period() {
        return period;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Cancels the task. A run already in progress is not interrupted. */
    public void cancel() {
        cancelled = true;
    }

    Runnable body() {
        return body;
    }

    long nextRun() {
        return nextRun;
    }

    void schedule(long nextRun, long sequence) {
        this.nextRun = nextRun;
        this.sequence = sequence;
    }

    long sequence() {
        return sequence;
    }
}
