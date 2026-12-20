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
public final class EntityDamage implements Vetoable {

    private final LivingEntityBridge victim;
    private final String damageTypeKey;
    private final Optional<EntityBridge> damager;
    private final Optional<EntityBridge> causing;
    private double amount;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public EntityDamage(
            LivingEntityBridge victim,
            String damageTypeKey,
            Optional<EntityBridge> damager,
            Optional<EntityBridge> causing,
            double amount,
            boolean vetoed) {
        this.victim = victim;
        this.damageTypeKey = damageTypeKey;
        this.damager = damager;
        this.causing = causing;
        this.amount = amount;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public EntityDamage(
            LivingEntityBridge victim,
            String damageTypeKey,
            Optional<EntityBridge> damager,
            Optional<EntityBridge> causing,
            double amount) {
        this(victim, damageTypeKey, damager, causing, amount, false);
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

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
