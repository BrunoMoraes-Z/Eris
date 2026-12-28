// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.VehicleMove;
import dev.brms.eris.bridge.VehicleTick;
import dev.brms.eris.mc1211.platform.VehiclePlace;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * The vehicle move hook of ADR-062 section 4 and the vehicle tick hook of ADR-070: one listener
 * after every entity's tick, registered only while a plugin listens to either. With the move hook
 * alone, a vehicle at rest costs six comparisons and allocates nothing.
 */
final class ErisVehicleMoves {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<VehicleMove> hook;
    private final ActivatingHookPoint<VehicleMove> active;
    private final SimpleHookPoint<VehicleTick> tickHook;
    private final ActivatingHookPoint<VehicleTick> tickActive;
    private final Consumer<EntityTickEvent.Post> listener = this::onTick;
    private final AtomicBoolean failed = new AtomicBoolean();
    // Guarded by this.
    private boolean closed;
    private boolean registered;
    private boolean moveWanted;
    // Server thread: the key of the last level, so that moving carts build no string each tick.
    private ServerLevel cachedLevel;
    private String cachedKey;
    // Counts activations of the move hook, so that a place kept from an earlier one is never
    // reported.
    private volatile int generation;

    ErisVehicleMoves(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("entity.vehicleMove", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
        this.tickHook = new SimpleHookPoint<>("entity.vehicleTick", logger);
        this.tickActive = new ActivatingHookPoint<>(tickHook, this::sync);
    }

    HookPoint<VehicleTick> tick() {
        return tickActive;
    }

    HookPoint<VehicleMove> move() {
        return active;
    }

    private synchronized void sync() {
        boolean move = !closed && hook.hasSubscribers();
        if (move && !moveWanted) {
            generation++;
        }
        moveWanted = move;
        boolean wanted = move || !closed && tickHook.hasSubscribers();
        if (wanted == registered) {
            return;
        }
        if (wanted) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.NORMAL, false, EntityTickEvent.Post.class, listener);
        } else {
            NeoForge.EVENT_BUS.unregister(listener);
            cachedLevel = null;
        }
        registered = wanted;
    }

    synchronized void close() {
        closed = true;
        sync();
    }

    private String key(ServerLevel level) {
        if (level != cachedLevel) {
            cachedKey = level.dimension().location().toString();
            cachedLevel = level;
        }
        return cachedKey;
    }

    private void record(VehiclePlace place, VehicleEntity vehicle) {
        place.eris$record(
                generation,
                vehicle.getX(),
                vehicle.getY(),
                vehicle.getZ(),
                vehicle.getYRot(),
                vehicle.getXRot());
    }

    private void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof VehicleEntity vehicle)
                || vehicle.isRemoved()
                || !(vehicle.level() instanceof ServerLevel level)) {
            return;
        }
        try {
            // As Paper: the place is read before the tick handlers, which may move the vehicle.
            double x = vehicle.getX();
            double y = vehicle.getY();
            double z = vehicle.getZ();
            float yaw = vehicle.getYRot();
            float pitch = vehicle.getXRot();
            boolean ticked = tickHook.hasSubscribers();
            if (ticked) {
                tickHook.fire(new VehicleTick(bridge.entity(vehicle)));
                if (vehicle.isRemoved() || vehicle.level() != level) {
                    return;
                }
            }
            if (!hook.hasSubscribers()) {
                return;
            }
            double fromX;
            double fromY;
            double fromZ;
            float fromYaw;
            float fromPitch;
            VehiclePlace place = null;
            if (vehicle instanceof AbstractMinecart) {
                fromX = vehicle.xo;
                fromY = vehicle.yo;
                fromZ = vehicle.zo;
                fromYaw = vehicle.yRotO;
                fromPitch = vehicle.xRotO;
            } else {
                place = (VehiclePlace) vehicle;
                if (place.eris$generation() != generation) {
                    record(place, vehicle);
                    return;
                }
                fromX = place.eris$x();
                fromY = place.eris$y();
                fromZ = place.eris$z();
                fromYaw = place.eris$yaw();
                fromPitch = place.eris$pitch();
            }
            if (fromX == x && fromY == y && fromZ == z && fromYaw == yaw && fromPitch == pitch) {
                // A tick handler may have moved it, which is not a move of the next tick.
                if (ticked && place != null) {
                    record(place, vehicle);
                }
                return;
            }
            String world = key(level);
            hook.fire(
                    new VehicleMove(
                            bridge.entity(vehicle),
                            new LocationRecord(world, fromX, fromY, fromZ, fromYaw, fromPitch),
                            new LocationRecord(world, x, y, z, yaw, pitch)));
            if (place != null) {
                // Read again: a handler may have moved it, which is not a move of the next tick.
                record(place, vehicle);
            }
        } catch (Throwable t) {
            if (failed.compareAndSet(false, true)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris vehicle tick hook failed and was skipped: " + t);
            }
        }
    }
}
