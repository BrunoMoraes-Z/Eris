// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PortalCreate;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.bridge.PortalExit;
import dev.brms.eris.bridge.PortalReady;
import dev.brms.eris.bridge.PortalTravel;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.Vec3d;
import io.papermc.paper.event.entity.EntityPortalReadyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.PortalType;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityPortalExitEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.util.Vector;

/**
 * {@code PlayerPortalEvent}, {@code EntityPortalEvent} and {@code PortalCreateEvent} (ADR-064). A
 * mod's portal arrives with the cause {@code UNKNOWN} and the type {@code CUSTOM}, and its radii do
 * nothing. A traveller may be in no world (Create), so only the payload says where it comes from.
 * Edits of the states of a portal about to be built are ignored.
 */
final class PortalEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    PortalEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onTravel(PortalTravel hook) {
        boolean player = hook.entity() instanceof PlayerBridge;
        if (!manager.hasListeners(player ? PlayerPortalEvent.class : EntityPortalEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(hook.entity());
        Location from = server.objects().location(hook.from());
        Location to = server.objects().location(hook.to());
        Location result;
        boolean cancelled;
        if (player) {
            PlayerPortalEvent event =
                    new PlayerPortalEvent(
                            (Player) entity,
                            from,
                            to,
                            ErisEntity.cause(hook.reason()),
                            hook.searchRadius(),
                            hook.canCreatePortal(),
                            hook.creationRadius());
            manager.callEvent(event);
            cancelled = event.isCancelled();
            result = event.getTo();
            hook.searchRadius(event.getSearchRadius());
            hook.creationRadius(event.getCreationRadius());
            hook.canCreatePortal(event.getCanCreatePortal());
        } else {
            EntityPortalEvent event =
                    new EntityPortalEvent(
                            entity,
                            from,
                            to,
                            hook.searchRadius(),
                            hook.canCreatePortal(),
                            hook.creationRadius(),
                            type(hook.reason()));
            manager.callEvent(event);
            cancelled = event.isCancelled();
            result = event.getTo();
            hook.searchRadius(event.getSearchRadius());
            hook.creationRadius(event.getCreationRadius());
            hook.canCreatePortal(event.getCanCreatePortal());
        }
        if (cancelled || result == null || result.getWorld() == null) {
            hook.cancelled(true);
            return;
        }
        // Only a change is written: any write to a mod's portal replaces the mod's arrival code.
        LocationRecord changed = server.objects().record(result);
        if (!changed.equals(hook.to())) {
            hook.to(changed);
        }
    }

    void onEnter(PortalEnter hook) {
        if (!manager.hasListeners(EntityPortalEnterEvent.class)) {
            return;
        }
        BlockRef block = hook.block();
        ErisWorld world = server.objects().worldByKey(block.worldKey());
        if (world == null) {
            return;
        }
        EntityPortalEnterEvent event =
                new EntityPortalEnterEvent(
                        server.objects().entity(hook.entity()),
                        new Location(world, block.pos().x(), block.pos().y(), block.pos().z()),
                        PortalType.valueOf(hook.type().name()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onReady(PortalReady hook) {
        if (!manager.hasListeners(EntityPortalReadyEvent.class)) {
            return;
        }
        World target =
                hook.target().map(world -> server.objects().worldByKey(world.key())).orElse(null);
        EntityPortalReadyEvent event =
                new EntityPortalReadyEvent(
                        server.objects().entity(hook.entity()),
                        target,
                        PortalType.valueOf(hook.type().name()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        World wanted = event.getTargetWorld();
        if (wanted == target) {
            return;
        }
        hook.target(
                wanted instanceof ErisWorld own
                        ? server.bridge().worlds().byKey(own.bridge().key())
                        : Optional.empty());
    }

    /** A cancel drops the edits and the travel goes on, as on Paper. */
    void onExit(PortalExit hook) {
        if (!manager.hasListeners(EntityPortalExitEvent.class)) {
            return;
        }
        Location to = server.objects().location(hook.to());
        Vec3d after = hook.velocityAfter();
        Vec3d before = hook.velocityBefore();
        EntityPortalExitEvent event =
                new EntityPortalExitEvent(
                        server.objects().entity(hook.entity()),
                        server.objects().location(hook.from()),
                        to.clone(),
                        new Vector(before.x(), before.y(), before.z()),
                        new Vector(after.x(), after.y(), after.z()));
        manager.callEvent(event);
        Location result = event.getTo();
        if (event.isCancelled() || result == null || result.getWorld() == null) {
            hook.cancelled(true);
            return;
        }
        if (!result.equals(to)) {
            hook.to(server.objects().record(result));
        }
        Vector velocity = event.getAfter();
        Vec3d wanted = new Vec3d(velocity.getX(), velocity.getY(), velocity.getZ());
        if (!wanted.equals(after)) {
            hook.velocityAfter(wanted);
        }
    }

    private static PortalType type(TeleportReason reason) {
        if (reason == TeleportReason.NETHER_PORTAL) {
            return PortalType.NETHER;
        }
        return reason == TeleportReason.END_PORTAL ? PortalType.ENDER : PortalType.CUSTOM;
    }

    void onCreate(PortalCreate hook) {
        if (!manager.hasListeners(PortalCreateEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        BlockChanges changes = hook.blocks();
        List<BlockState> states = new ArrayList<>(changes.size());
        for (int i = 0; i < changes.size(); i++) {
            BlockCoord at = changes.position(i);
            states.add(
                    server.objects()
                            .blockState(
                                    (ErisBlock) world.getBlockAt(at.x(), at.y(), at.z()),
                                    server.blocks().data(changes.state(i)),
                                    true));
        }
        PortalCreateEvent event =
                new PortalCreateEvent(
                        states,
                        world,
                        hook.entity().map(server.objects()::entity).orElse(null),
                        PortalCreateEvent.CreateReason.valueOf(hook.reason().name()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }
}
