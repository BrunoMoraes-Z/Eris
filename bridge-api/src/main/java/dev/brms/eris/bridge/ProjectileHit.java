// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A projectile is about to act on what it hit (ADR-065; Bukkit {@code ProjectileHitEvent}). As on
 * Paper a cancel depends on the target:
 *
 * <ul>
 *   <li>an entity: the projectile does nothing to it and flies on;
 *   <li>a block: the projectile lands all the same, but the block does not react (a target, a bell,
 *       TNT, a chorus flower).
 * </ul>
 *
 * <p>Not {@link Vetoable}: an impact a mod cancelled fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class ProjectileHit {

    private final EntityBridge projectile;
    private final ProjectileImpact impact;
    private boolean cancelled;

    public ProjectileHit(EntityBridge projectile, ProjectileImpact impact) {
        this.projectile = Objects.requireNonNull(projectile, "projectile");
        this.impact = Objects.requireNonNull(impact, "impact");
    }

    public EntityBridge projectile() {
        return projectile;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
