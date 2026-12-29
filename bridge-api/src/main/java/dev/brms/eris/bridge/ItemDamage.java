// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An item is about to lose durability. Main thread; a handler must not retain the instance. */
public final class ItemDamage {

    private final LivingEntityBridge entity;
    private final LiveStack item;
    private int damage;
    private final int originalDamage;
    private boolean cancelled;

    public ItemDamage(LivingEntityBridge entity, LiveStack item, int damage, int originalDamage) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.item = Objects.requireNonNull(item, "item");
        this.damage = damage;
        this.originalDamage = originalDamage;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public LiveStack item() {
        return item;
    }

    public int damage() {
        return damage;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void damage(int damage) {
        if (damage != this.damage) {
            this.damage = Math.max(0, damage);
        }
    }

    public int originalDamage() {
        return originalDamage;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
