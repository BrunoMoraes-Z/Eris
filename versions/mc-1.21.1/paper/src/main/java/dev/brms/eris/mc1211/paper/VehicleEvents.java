// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.EntityMount;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import dev.brms.eris.bridge.VehicleHitBlock;
import dev.brms.eris.bridge.VehicleHitEntity;
import dev.brms.eris.bridge.VehicleMove;
import dev.brms.eris.bridge.VehicleTick;
import java.util.Optional;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.vehicle.VehicleBlockCollisionEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleEntityCollisionEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.vehicle.VehicleUpdateEvent;
import org.bukkit.util.Vector;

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

    void onTick(VehicleTick hook) {
        if (manager.hasListeners(VehicleUpdateEvent.class)
                && server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle) {
            manager.callEvent(new VehicleUpdateEvent(vehicle));
        }
    }

    /**
     * Paper's pickup and collision flags of the event are not read back: the server of build 133
     * never reads them.
     */
    void onHitEntity(VehicleHitEntity hook) {
        if (!manager.hasListeners(VehicleEntityCollisionEvent.class)
                || !(server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle)) {
            return;
        }
        VehicleEntityCollisionEvent event =
                new VehicleEntityCollisionEvent(vehicle, server.objects().entity(hook.other()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onHitBlock(VehicleHitBlock hook) {
        BlockRef ref = hook.block();
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        if (!manager.hasListeners(VehicleBlockCollisionEvent.class)
                || world == null
                || !(server.objects().entity(hook.vehicle()) instanceof Vehicle vehicle)) {
            return;
        }
        Block block = world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
        Vector velocity = new Vector(hook.velocity().x(), hook.velocity().y(), hook.velocity().z());
        manager.callEvent(new VehicleBlockCollisionEvent(vehicle, block, velocity));
    }

    private Entity attacker(Optional<EntityBridge> attacker) {
        return attacker.map(server.objects()::entity).orElse(null);
    }
}
