// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A projectile hit a target block. Main thread; a handler must not retain the instance. */
public final class TargetHit {

    private final EntityBridge projectile;
    private final ProjectileImpact impact;
    private int strength;
    private boolean cancelled;

    public TargetHit(EntityBridge projectile, ProjectileImpact impact, int strength) {
        this.projectile = Objects.requireNonNull(projectile, "projectile");
        this.impact = Objects.requireNonNull(impact, "impact");
        this.strength = strength;
    }

    public EntityBridge projectile() {
        return projectile;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    public int strength() {
        return strength;
    }

    /** Setting the current value changes nothing. Kept within 0 and 15. */
    public void strength(int strength) {
        if (strength != this.strength) {
            this.strength = Math.min(15, Math.max(0, strength));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
