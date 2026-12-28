// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The center of a world border is about to change (ADR-070). */
public final class BorderCenter {

    private final WorldBridge world;
    private final double oldX;
    private final double oldZ;
    private double newX;
    private double newZ;
    private boolean cancelled;

    public BorderCenter(WorldBridge world, double oldX, double oldZ, double newX, double newZ) {
        this.world = Objects.requireNonNull(world, "world");
        this.oldX = oldX;
        this.oldZ = oldZ;
        this.newX = newX;
        this.newZ = newZ;
    }

    public WorldBridge world() {
        return world;
    }

    public double oldX() {
        return oldX;
    }

    public double oldZ() {
        return oldZ;
    }

    public double newX() {
        return newX;
    }

    public void newX(double newX) {
        this.newX = newX;
    }

    public double newZ() {
        return newZ;
    }

    public void newZ(double newZ) {
        this.newZ = newZ;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
