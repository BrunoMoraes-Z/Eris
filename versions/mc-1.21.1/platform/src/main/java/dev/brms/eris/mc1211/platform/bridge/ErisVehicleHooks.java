// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/**
 * The vehicle damage and destroy hooks of ADR-062, decided at the action site by the vehicle Mixins
 * after every mod had its say, so a cancel is final. Each site's switch ({@link
 * VehicleMixinSupport}) is on only while a plugin listens to its event.
 */
final class ErisVehicleHooks
        implements VehicleHooks, VehicleMixinSupport.Damage, VehicleMixinSupport.Destroy {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<VehicleDamage> damageHook;
    private final SimpleHookPoint<VehicleDestroy> destroyHook;
    private final ActivatingHookPoint<VehicleDamage> damageActive;
    private final ActivatingHookPoint<VehicleDestroy> destroyActive;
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
    }

    @Override
    public HookPoint<VehicleDamage> damage() {
        return damageActive;
    }

    @Override
    public HookPoint<VehicleDestroy> destroy() {
        return destroyActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        VehicleMixinSupport.set(
                damageHook.hasSubscribers() ? this : null,
                destroyHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        VehicleMixinSupport.clear(this);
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
            damageHook.fire(payload);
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
            destroyHook.fire(payload);
            return payload.cancelled() || vehicle.isRemoved();
        } catch (Throwable t) {
            failed("destroy", t);
            return false;
        }
    }

    private Optional<EntityBridge> wrap(Entity entity) {
        return entity == null ? Optional.empty() : Optional.of(bridge.entity(entity));
    }
}
