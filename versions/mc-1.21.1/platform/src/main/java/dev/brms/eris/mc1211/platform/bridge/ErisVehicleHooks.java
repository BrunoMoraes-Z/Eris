// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.EntityMount;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import dev.brms.eris.bridge.VehicleHitBlock;
import dev.brms.eris.bridge.VehicleHitEntity;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.bridge.VehicleMove;
import dev.brms.eris.bridge.VehicleTick;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The vehicle and riding hooks of ADR-062, decided at the action site by the vehicle Mixins after
 * every mod had its say, so a cancel is final. Each site's switch ({@link VehicleMixinSupport}) is
 * on only while a plugin listens to its event.
 */
final class ErisVehicleHooks
        implements VehicleHooks,
                VehicleMixinSupport.Damage,
                VehicleMixinSupport.Destroy,
                VehicleMixinSupport.HitEntity,
                VehicleMixinSupport.HitBlock,
                RidingMixinSupport.Mount,
                RidingMixinSupport.Dismount {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<VehicleDamage> damageHook;
    private final SimpleHookPoint<VehicleDestroy> destroyHook;
    private final ActivatingHookPoint<VehicleDamage> damageActive;
    private final ActivatingHookPoint<VehicleDestroy> destroyActive;
    private final SimpleHookPoint<EntityMount> mountHook;
    private final SimpleHookPoint<EntityDismount> dismountHook;
    private final ActivatingHookPoint<EntityMount> mountActive;
    private final ActivatingHookPoint<EntityDismount> dismountActive;
    private final SimpleHookPoint<VehicleHitEntity> hitEntityHook;
    private final SimpleHookPoint<VehicleHitBlock> hitBlockHook;
    private final ActivatingHookPoint<VehicleHitEntity> hitEntityActive;
    private final ActivatingHookPoint<VehicleHitBlock> hitBlockActive;
    private final ErisVehicleMoves moves;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisVehicleHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.damageHook = new SimpleHookPoint<>("entity.vehicleDamage", logger);
        this.destroyHook = new SimpleHookPoint<>("entity.vehicleDestroy", logger);
        this.damageActive = new ActivatingHookPoint<>(damageHook, this::sync);
        this.destroyActive = new ActivatingHookPoint<>(destroyHook, this::sync);
        this.hitEntityHook = new SimpleHookPoint<>("entity.vehicleHitEntity", logger);
        this.hitBlockHook = new SimpleHookPoint<>("entity.vehicleHitBlock", logger);
        this.hitEntityActive = new ActivatingHookPoint<>(hitEntityHook, this::sync);
        this.hitBlockActive = new ActivatingHookPoint<>(hitBlockHook, this::sync);
        this.moves = new ErisVehicleMoves(bridge, logger);
        this.mountHook = new SimpleHookPoint<>("entity.mount", logger);
        this.dismountHook = new SimpleHookPoint<>("entity.dismount", logger);
        this.mountActive = new ActivatingHookPoint<>(mountHook, this::sync);
        this.dismountActive = new ActivatingHookPoint<>(dismountHook, this::sync);
    }

    @Override
    public HookPoint<VehicleDamage> damage() {
        return damageActive;
    }

    @Override
    public HookPoint<VehicleDestroy> destroy() {
        return destroyActive;
    }

    @Override
    public HookPoint<EntityMount> mount() {
        return mountActive;
    }

    @Override
    public HookPoint<EntityDismount> dismount() {
        return dismountActive;
    }

    @Override
    public HookPoint<VehicleMove> move() {
        return moves.move();
    }

    @Override
    public HookPoint<VehicleTick> tick() {
        return moves.tick();
    }

    @Override
    public HookPoint<VehicleHitEntity> hitEntity() {
        return hitEntityActive;
    }

    @Override
    public HookPoint<VehicleHitBlock> hitBlock() {
        return hitBlockActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        VehicleMixinSupport.set(
                damageHook.hasSubscribers() ? this : null,
                destroyHook.hasSubscribers() ? this : null);
        VehicleMixinSupport.setCollisions(
                hitEntityHook.hasSubscribers() ? this : null,
                hitBlockHook.hasSubscribers() ? this : null);
        RidingMixinSupport.set(
                mountHook.hasSubscribers() ? this : null,
                dismountHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        VehicleMixinSupport.clear(this);
        RidingMixinSupport.clear(this);
        moves.close();
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris vehicle hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public float damage(Entity vehicle, DamageSource source, float amount) {
        try {
            if (!damageHook.hasSubscribers()) {
                return amount;
            }
            VehicleDamage payload =
                    new VehicleDamage(bridge.entity(vehicle), wrap(source.getEntity()), amount);
            PromotionGuard.fire(damageHook, payload);
            // A listener that removed the vehicle, or moved it to another dimension, leaves this
            // object nothing to damage: going on would drop it (and its contents) a second time.
            return payload.cancelled() || vehicle.isRemoved()
                    ? Float.NaN
                    : (float) payload.damage();
        } catch (Throwable t) {
            failed("damage", t);
            return amount;
        }
    }

    @Override
    public boolean destroyRefused(Entity vehicle, Entity attacker) {
        try {
            if (!destroyHook.hasSubscribers()) {
                return false;
            }
            VehicleDestroy payload = new VehicleDestroy(bridge.entity(vehicle), wrap(attacker));
            PromotionGuard.fire(destroyHook, payload);
            return payload.cancelled() || vehicle.isRemoved();
        } catch (Throwable t) {
            failed("destroy", t);
            return false;
        }
    }

    @Override
    public boolean mountRefused(Entity rider, Entity mount) {
        try {
            if (!mountHook.hasSubscribers()) {
                return false;
            }
            EntityMount payload = new EntityMount(bridge.entity(rider), bridge.entity(mount));
            mountHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("mount", t);
            return false;
        }
    }

    @Override
    public boolean dismountRefused(Entity rider, Entity mount, boolean cancellable) {
        try {
            if (!dismountHook.hasSubscribers()) {
                return false;
            }
            EntityDismount payload =
                    new EntityDismount(bridge.entity(rider), bridge.entity(mount), cancellable);
            dismountHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("dismount", t);
            return false;
        }
    }

    @Override
    public boolean collisionRefused(Entity vehicle, Entity other) {
        try {
            if (!hitEntityHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            var level = vehicle.level();
            VehicleHitEntity payload =
                    new VehicleHitEntity(bridge.entity(vehicle), bridge.entity(other));
            hitEntityHook.fire(payload);
            // A handler that removed either side, or sent it away, leaves no contact to make.
            return payload.cancelled()
                    || vehicle.isRemoved()
                    || other.isRemoved()
                    || vehicle.level() != level
                    || other.level() != level;
        } catch (Throwable t) {
            failed("hitEntity", t);
            return false;
        }
    }

    /**
     * The block is the one Paper picks: the vehicle's own, one step towards where it was stopped.
     * Air is not reported.
     */
    @Override
    public void hitBlock(Entity vehicle, Vec3 original, Vec3 wanted, Vec3 collided) {
        try {
            if (!hitBlockHook.hasSubscribers()
                    || PromotionGuard.active()
                    || !(vehicle.level() instanceof ServerLevel level)) {
                return;
            }
            BlockPos at = vehicle.blockPosition();
            if (wanted.x > collided.x) {
                at = at.east();
            } else if (wanted.x < collided.x) {
                at = at.west();
            } else if (wanted.z > collided.z) {
                at = at.south();
            } else if (wanted.z < collided.z) {
                at = at.north();
            }
            if (!level.isLoaded(at) || level.getBlockState(at).isAir()) {
                return;
            }
            hitBlockHook.fire(
                    new VehicleHitBlock(
                            bridge.entity(vehicle),
                            new BlockRef(
                                    level.dimension().location().toString(),
                                    new BlockCoord(at.getX(), at.getY(), at.getZ())),
                            new Vec3d(original.x, original.y, original.z)));
        } catch (Throwable t) {
            failed("hitBlock", t);
        }
    }

    private Optional<EntityBridge> wrap(Entity entity) {
        return entity == null ? Optional.empty() : Optional.of(bridge.entity(entity));
    }
}
