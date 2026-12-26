// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/**
 * Entry of the vehicle Mixins into the bridge (ADR-062). Each hook switch is one volatile handler
 * field, null unless a plugin listens. A handler never throws and never turns a "no" of the game or
 * of a mod into a "yes".
 */
public final class VehicleMixinSupport {

    /** A vehicle about to take damage. */
    public interface Damage {
        /**
         * @return the damage to deal, or NaN when a plugin refused it or removed the vehicle
         */
        float damage(Entity vehicle, DamageSource source, float amount);
    }

    /** A vehicle about to break. */
    public interface Destroy {
        /**
         * @param attacker the responsible entity, or null
         * @return true when a plugin refused it, or removed the vehicle itself
         */
        boolean destroyRefused(Entity vehicle, Entity attacker);
    }

    private static volatile Damage damage;
    private static volatile Destroy destroy;

    private VehicleMixinSupport() {}

    public static Damage damage() {
        return damage;
    }

    public static Destroy destroy() {
        return destroy;
    }

    public static void set(Damage damageHandler, Destroy destroyHandler) {
        damage = damageHandler;
        destroy = destroyHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (damage == handler) {
            damage = null;
        }
        if (destroy == handler) {
            destroy = null;
        }
    }

    /** As {@link Damage#damage}; {@code amount} unchanged off the server thread. */
    public static float damage(Damage handler, Entity vehicle, DamageSource source, float amount) {
        ServerLevel level = FireMixinSupport.serverLevel(vehicle.level());
        if (level == null) {
            return amount;
        }
        // The game may be recording block snapshots (a mod's item that hurts while it is used): a
        // plugin's own writes during the event must not become part of that use.
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.damage(vehicle, source, amount);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** As {@link Destroy#destroyRefused}; false off the server thread. */
    public static boolean destroyRefused(Destroy handler, Entity vehicle, Entity attacker) {
        ServerLevel level = FireMixinSupport.serverLevel(vehicle.level());
        if (level == null) {
            return false;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.destroyRefused(vehicle, attacker);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }
}
