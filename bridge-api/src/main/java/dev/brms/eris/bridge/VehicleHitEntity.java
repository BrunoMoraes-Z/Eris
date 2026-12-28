// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A vehicle and another entity are about to collide (ADR-070). */
public final class VehicleHitEntity {

    private final EntityBridge vehicle;
    private final EntityBridge other;
    private boolean cancelled;

    public VehicleHitEntity(EntityBridge vehicle, EntityBridge other) {
        this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
        this.other = Objects.requireNonNull(other, "other");
    }

    public EntityBridge vehicle() {
        return vehicle;
    }

    public EntityBridge other() {
        return other;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
