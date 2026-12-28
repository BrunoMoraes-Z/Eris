// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The time of a world is about to jump (ADR-070). */
public final class TimeSkip {

    /** Why the time jumps. */
    public enum Cause {
        NIGHT_SKIP,
        COMMAND,
        CUSTOM
    }

    private final WorldBridge world;
    private final Cause cause;
    private long amount;
    private boolean cancelled;

    public TimeSkip(WorldBridge world, Cause cause, long amount) {
        this.world = Objects.requireNonNull(world, "world");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.amount = amount;
    }

    public WorldBridge world() {
        return world;
    }

    public Cause cause() {
        return cause;
    }

    /** The ticks added. */
    public long amount() {
        return amount;
    }

    public void amount(long amount) {
        this.amount = amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
