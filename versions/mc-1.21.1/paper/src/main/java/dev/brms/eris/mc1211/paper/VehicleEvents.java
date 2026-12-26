// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import java.util.Optional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;

/**
 * The Bukkit events behind the vehicle damage and destroy hooks (ADR-062), as Paper's {@code
 * VehicleEntity#hurt} and {@code Boat#checkFallDamage} build them: the attacker is the responsible
 * entity or null. Each handler checks for a listener before it builds anything.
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

    private Entity attacker(Optional<EntityBridge> attacker) {
        return attacker.map(server.objects()::entity).orElse(null);
    }
}
