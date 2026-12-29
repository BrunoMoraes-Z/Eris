// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/** A water bottle is about to splash. Main thread; a handler must not retain the instance. */
public final class WaterSplash {

    private final EntityBridge potion;
    private final ProjectileImpact impact;
    private final List<PotionSplash.Affected> affected;
    private List<LivingEntityBridge> damage;
    private List<LivingEntityBridge> rehydrate;
    private List<LivingEntityBridge> extinguish;
    private boolean cancelled;

    public WaterSplash(
            EntityBridge potion,
            ProjectileImpact impact,
            List<PotionSplash.Affected> affected,
            List<LivingEntityBridge> damage,
            List<LivingEntityBridge> rehydrate,
            List<LivingEntityBridge> extinguish) {
        this.potion = Objects.requireNonNull(potion, "potion");
        this.impact = Objects.requireNonNull(impact, "impact");
        this.affected = List.copyOf(affected);
        this.damage = List.copyOf(damage);
        this.rehydrate = List.copyOf(rehydrate);
        this.extinguish = List.copyOf(extinguish);
    }

    public EntityBridge potion() {
        return potion;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    /** The living entities the splash reaches, with their intensity. */
    public List<PotionSplash.Affected> affected() {
        return affected;
    }

    public List<LivingEntityBridge> damage() {
        return damage;
    }

    public void damage(List<LivingEntityBridge> damage) {
        this.damage = List.copyOf(damage);
    }

    public List<LivingEntityBridge> rehydrate() {
        return rehydrate;
    }

    public void rehydrate(List<LivingEntityBridge> rehydrate) {
        this.rehydrate = List.copyOf(rehydrate);
    }

    public List<LivingEntityBridge> extinguish() {
        return extinguish;
    }

    public void extinguish(List<LivingEntityBridge> extinguish) {
        this.extinguish = List.copyOf(extinguish);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
