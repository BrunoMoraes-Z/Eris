// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A living entity is about to take damage, fired on the main thread before armor, enchantment and
 * absorption reduce it (the amount Bukkit's {@code EntityDamageEvent#getDamage} reports). A cancel
 * leaves health, the damage animation and invulnerability untouched; a changed {@code amount} is
 * written back as the incoming amount. Fired for every living victim (players, mobs, mod creatures)
 * and every source (mod damage sources included); {@code damager} is the direct entity (the arrow,
 * not its shooter) and {@code causing} the responsible one (the shooter).
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityDamage {

    private final LivingEntityBridge victim;
    private final String damageTypeKey;
    private final Optional<EntityBridge> damager;
    private final Optional<EntityBridge> causing;
    private double amount;
    private boolean cancelled;

    public EntityDamage(
            LivingEntityBridge victim,
            String damageTypeKey,
            Optional<EntityBridge> damager,
            Optional<EntityBridge> causing,
            double amount) {
        this.victim = victim;
        this.damageTypeKey = damageTypeKey;
        this.damager = damager;
        this.causing = causing;
        this.amount = amount;
    }

    public LivingEntityBridge victim() {
        return victim;
    }

    /** The damage type key, for example {@code minecraft:player_attack} or a mod's own. */
    public String damageTypeKey() {
        return damageTypeKey;
    }

    public Optional<EntityBridge> damager() {
        return damager;
    }

    public Optional<EntityBridge> causing() {
        return causing;
    }

    public double amount() {
        return amount;
    }

    public void amount(double amount) {
        this.amount = amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
