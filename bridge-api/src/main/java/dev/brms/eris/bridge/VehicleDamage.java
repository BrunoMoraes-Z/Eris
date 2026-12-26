// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A vehicle is about to take damage (ADR-062). Bukkit: {@code VehicleDamageEvent}. Fired after the
 * game's invulnerability test and before the vehicle shakes. A cancel leaves the vehicle untouched.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class VehicleDamage {

    private final EntityBridge vehicle;
    private final Optional<EntityBridge> attacker;
    private double damage;
    private boolean cancelled;

    public VehicleDamage(EntityBridge vehicle, Optional<EntityBridge> attacker, double damage) {
        this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
        this.attacker = Objects.requireNonNull(attacker, "attacker");
        this.damage = damage;
    }

    public EntityBridge vehicle() {
        return vehicle;
    }

    /**
     * The responsible entity, as Paper gives it: the shooter and not the arrow, whoever lit the TNT
     * and not the TNT. Empty when nobody is.
     */
    public Optional<EntityBridge> attacker() {
        return attacker;
    }

    /** The damage; the vehicle adds ten times this to what it has and breaks above 40. */
    public double damage() {
        return damage;
    }

    public void damage(double damage) {
        this.damage = damage;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
