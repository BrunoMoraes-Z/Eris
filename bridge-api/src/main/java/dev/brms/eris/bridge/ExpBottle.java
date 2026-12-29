// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A bottle of experience broke. Main thread; a handler must not retain the instance. */
public final class ExpBottle {

    private final EntityBridge projectile;
    private final ProjectileImpact impact;
    private int amount;
    private boolean effect;
    private boolean cancelled;

    public ExpBottle(EntityBridge projectile, ProjectileImpact impact, int amount, boolean effect) {
        this.projectile = Objects.requireNonNull(projectile, "projectile");
        this.impact = Objects.requireNonNull(impact, "impact");
        this.amount = amount;
        this.effect = effect;
    }

    public EntityBridge projectile() {
        return projectile;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    public int amount() {
        return amount;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void amount(int amount) {
        if (amount != this.amount) {
            this.amount = Math.max(0, amount);
        }
    }

    /** Whether the splash is shown. */
    public boolean effect() {
        return effect;
    }

    public void effect(boolean effect) {
        this.effect = effect;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
