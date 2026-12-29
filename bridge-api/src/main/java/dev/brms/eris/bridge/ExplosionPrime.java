// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An entity is about to explode. Main thread; a handler must not retain the instance. */
public final class ExplosionPrime {

    private final EntityBridge entity;
    private float radius;
    private boolean fire;
    private boolean cancelled;

    public ExplosionPrime(EntityBridge entity, float radius, boolean fire) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.radius = radius;
        this.fire = fire;
    }

    public EntityBridge entity() {
        return entity;
    }

    public float radius() {
        return radius;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void radius(float radius) {
        if (radius != this.radius) {
            this.radius = Math.max(0f, radius);
        }
    }

    public boolean fire() {
        return fire;
    }

    public void fire(boolean fire) {
        this.fire = fire;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
