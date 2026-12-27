// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.EntityMount;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import dev.brms.eris.bridge.VehicleMove;
import java.util.Optional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

/**
 * The Bukkit events behind the vehicle and riding hooks (ADR-062), as Paper's {@code
 * VehicleEntity#hurt}, {@code Boat#checkFallDamage}, {@code Entity#startRiding} and {@code
 * Entity#removePassenger} build them: the attacker is the responsible entity or null; entering and
 * leaving a {@code Vehicle} fire the vehicle event first and, unless it was cancelled, the entity
 * event. Each handler checks for a listener before it builds anything.
 */
final class VehicleEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    VehicleEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onDamage(VehicleDamage hook) {
        if (!manager.hasListeners(VehicleDamageEvent.class)
                || !(server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle)) {
            return;
        }
        VehicleDamageEvent event =
                new VehicleDamageEvent(vehicle, attacker(hook.attacker()), hook.damage());
        manager.callEvent(event);
        hook.damage(event.getDamage());
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onDestroy(VehicleDestroy hook) {
        if (!manager.hasListeners(VehicleDestroyEvent.class)
                || !(server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle)) {
            return;
        }
        VehicleDestroyEvent event = new VehicleDestroyEvent(vehicle, attacker(hook.attacker()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onMount(EntityMount hook) {
        if (!manager.hasListeners(VehicleEnterEvent.class)
                && !manager.hasListeners(EntityMountEvent.class)) {
            return;
        }
        Entity rider = server.objects().entity(hook.rider());
        Entity mount = server.objects().entity(hook.mount());
        if (mount instanceof Vehicle vehicle && rider instanceof LivingEntity) {
            VehicleEnterEvent event = new VehicleEnterEvent(vehicle, rider);
            manager.callEvent(event);
            if (event.isCancelled()) {
                hook.cancelled(true);
                return;
            }
        }
        EntityMountEvent event = new EntityMountEvent(rider, mount);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onDismount(EntityDismount hook) {
        if (!manager.hasListeners(VehicleExitEvent.class)
                && !manager.hasListeners(EntityDismountEvent.class)) {
            return;
        }
        Entity rider = server.objects().entity(hook.rider());
        Entity mount = server.objects().entity(hook.mount());
        if (mount instanceof Vehicle vehicle && rider instanceof LivingEntity living) {
            VehicleExitEvent event = new VehicleExitEvent(vehicle, living, hook.cancellable());
            manager.callEvent(event);
            if (event.isCancelled()) {
                hook.cancelled(true);
                return;
            }
        }
        EntityDismountEvent event = new EntityDismountEvent(rider, mount, hook.cancellable());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onMove(VehicleMove hook) {
        if (!manager.hasListeners(VehicleMoveEvent.class)
                || !(server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle)) {
            return;
        }
        manager.callEvent(
                new VehicleMoveEvent(
                        vehicle,
                        server.objects().location(hook.from()),
                        server.objects().location(hook.to())));
    }

    private Entity attacker(Optional<EntityBridge> attacker) {
        return attacker.map(server.objects()::entity).orElse(null);
    }
}
