// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of vehicles and of riding (ADR-062), reached through {@link EntityHooks#vehicles()}.
 * All fire on the main thread, for mod entities too, after every mod had its say, so a cancel is
 * final and a change a mod refused fires nothing. Each is subscribed only while a plugin listens to
 * a matching Bukkit event.
 *
 * <p>A <em>vehicle</em> here is an entity whose {@link EntityBridge#entityKind()} is {@link
 * EntityKind#MINECART}, {@link EntityKind#BOAT}, {@link EntityKind#CHEST_BOAT} or {@link
 * EntityKind#VEHICLE}. {@link #mount()} and {@link #dismount()} are wider: they fire for whatever
 * is ridden, and the binding decides whether Bukkit calls it a vehicle.
 */
public interface VehicleHooks {

    /** A vehicle is about to take damage. Every source. */
    @AnyThread
    default HookPoint<VehicleDamage> damage() {
        return HookPoint.none();
    }

    /** A vehicle is about to break because of damage or a fall. Every source. */
    @AnyThread
    default HookPoint<VehicleDestroy> destroy() {
        return HookPoint.none();
    }

    /** An entity is about to ride another one. */
    @AnyThread
    default HookPoint<EntityMount> mount() {
        return HookPoint.none();
    }

    /** An entity is about to leave what it rides. */
    @AnyThread
    default HookPoint<EntityDismount> dismount() {
        return HookPoint.none();
    }

    /** A vehicle moved in this tick. Hot: see {@link VehicleMove}. */
    @AnyThread
    default HookPoint<VehicleMove> move() {
        return HookPoint.none();
    }

    /** A vehicle was ticked (ADR-070). Hot. */
    @AnyThread
    default HookPoint<VehicleTick> tick() {
        return HookPoint.none();
    }

    /** A vehicle and an entity are about to collide (ADR-070). */
    @AnyThread
    default HookPoint<VehicleHitEntity> hitEntity() {
        return HookPoint.none();
    }

    /** A vehicle hit a block (ADR-070). */
    @AnyThread
    default HookPoint<VehicleHitBlock> hitBlock() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static VehicleHooks none() {
        return new VehicleHooks() {};
    }
}
