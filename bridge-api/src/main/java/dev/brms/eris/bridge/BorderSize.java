// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The size of a world border is about to change (ADR-070). */
public final class BorderSize {

    private final WorldBridge world;
    private final boolean moving;
    private final double from;
    private double to;
    private long millis;
    private boolean cancelled;

    public BorderSize(WorldBridge world, boolean moving, double from, double to, long millis) {
        this.world = Objects.requireNonNull(world, "world");
        this.moving = moving;
        this.from = from;
        this.to = to;
        this.millis = millis;
    }

    public WorldBridge world() {
        return world;
    }

    /**
     * How the change started: whether the border was asked to move over time. After the hook an
     * instant change with {@link #millis()} above 0 becomes a move.
     */
    public boolean moving() {
        return moving;
    }

    public double from() {
        return from;
    }

    public double to() {
        return to;
    }

    public void to(double to) {
        this.to = to;
    }

    /** How long the move takes. */
    public long millis() {
        return millis;
    }

    public void millis(long millis) {
        this.millis = millis;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
