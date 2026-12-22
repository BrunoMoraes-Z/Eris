// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * Damage is about to act on an entity that never reaches {@link GameplayHooks#damage()}: an item
 * frame that holds an item, an end crystal or an armor stand (ADR-039; Bukkit {@code
 * EntityDamageEvent} and its subclasses). Fired on the main thread for every source, before the
 * item drops, the crystal explodes or the stand reacts. A cancel leaves the entity untouched.
 *
 * <p>Not {@link Vetoable}: when a mod made the entity invulnerable there is nothing to deliver.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class ObjectDamage {

    private final EntityBridge victim;
    private final String damageTypeKey;
    private final Optional<EntityBridge> damager;
    private final Optional<EntityBridge> causing;
    private final double amount;
    private boolean cancelled;

    public ObjectDamage(
            EntityBridge victim,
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

    public EntityBridge victim() {
        return victim;
    }

    /** The damage type key, for example {@code minecraft:player_attack} or a mod's own. */
    public String damageTypeKey() {
        return damageTypeKey;
    }

    /** The direct entity (the arrow, not its shooter). */
    public Optional<EntityBridge> damager() {
        return damager;
    }

    /** The responsible entity (the shooter). */
    public Optional<EntityBridge> causing() {
        return causing;
    }

    /** The amount, read-only: these entities break or drop whatever the amount is. */
    public double amount() {
        return amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
