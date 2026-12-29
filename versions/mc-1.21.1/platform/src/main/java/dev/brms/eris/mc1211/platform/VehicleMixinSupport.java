// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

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

    /** A vehicle and another entity about to collide (ADR-070). */
    public interface HitEntity {
        /**
         * @return true when a plugin refused it
         */
        boolean collisionRefused(Entity vehicle, Entity other);
    }

    /** A vehicle stopped by a block (ADR-070). */
    public interface HitBlock {
        /**
         * @param original the movement asked of the vehicle, before the game changed it
         * @param wanted the movement the game tried
         * @param collided what the blocks left of it
         */
        void hitBlock(Entity vehicle, Vec3 original, Vec3 wanted, Vec3 collided);
    }

    private static volatile Damage damage;
    private static volatile Destroy destroy;
    private static volatile HitEntity hitEntity;
    private static volatile HitBlock hitBlock;

    // Server thread: above 0 while a contact that was already asked about is being carried out.
    private static int asked;

    private VehicleMixinSupport() {}

    public static Damage damage() {
        return damage;
    }

    public static Destroy destroy() {
        return destroy;
    }

    public static HitEntity hitEntity() {
        return hitEntity;
    }

    public static HitBlock hitBlock() {
        return hitBlock;
    }

    public static void set(Damage damageHandler, Destroy destroyHandler) {
        damage = damageHandler;
        destroy = destroyHandler;
    }

    public static void setCollisions(HitEntity entityHandler, HitBlock blockHandler) {
        hitEntity = entityHandler;
        hitBlock = blockHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (damage == handler) {
            damage = null;
        }
        if (destroy == handler) {
            destroy = null;
        }
        if (hitEntity == handler) {
            hitEntity = null;
        }
        if (hitBlock == handler) {
            hitBlock = null;
        }
    }

    /**
     * Whether a plugin refused the contact of {@code vehicle} with {@code other}. False off the
     * server thread, and for a contact that {@link #beginAsked} says was asked about already.
     */
    public static boolean collisionRefused(HitEntity handler, Entity vehicle, Entity other) {
        ServerLevel level = FireMixinSupport.serverLevel(vehicle.level());
        if (level == null || asked > 0) {
            return false;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.collisionRefused(vehicle, other);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** Server thread. The contact under way was asked about; pair with {@link #endAsked}. */
    public static void beginAsked() {
        asked++;
    }

    public static void endAsked() {
        asked--;
    }

    /** As {@link HitBlock#hitBlock}; nothing off the server thread. */
    public static void hitBlock(
            HitBlock handler, Entity vehicle, Vec3 original, Vec3 wanted, Vec3 collided) {
        ServerLevel level = FireMixinSupport.serverLevel(vehicle.level());
        if (level == null) {
            return;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            handler.hitBlock(vehicle, original, wanted, collided);
        } finally {
            level.captureBlockSnapshots = capturing;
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
