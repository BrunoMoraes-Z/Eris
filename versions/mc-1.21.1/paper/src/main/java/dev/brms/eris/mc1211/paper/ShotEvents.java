// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import com.destroystokyo.paper.event.player.PlayerReadyArrowEvent;
import dev.brms.eris.bridge.BodyArrows;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;
import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.ArrowBodyCountChangeEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * The Bukkit events of ADR-071 track I3 (shots). Each handler checks for a listener before it
 * builds anything.
 */
final class ShotEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ShotEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /** As Paper, a rocket that boosts a gliding player has its own event and no other. */
    void onLaunch(ProjectileLaunch hook) {
        if (hook.elytraBoost()) {
            onBoost(hook);
            return;
        }
        if (!manager.hasListeners(PlayerLaunchProjectileEvent.class)
                || !(server.objects().entity(hook.projectile()) instanceof Projectile projectile)) {
            return;
        }
        var event =
                new PlayerLaunchProjectileEvent(
                        server.objects().player(hook.player()),
                        server.objects().mirror(hook.item()),
                        projectile);
        event.setShouldConsume(hook.consume());
        manager.callEvent(event);
        hook.consume(event.shouldConsume());
        hook.cancelled(event.isCancelled());
    }

    private void onBoost(ProjectileLaunch hook) {
        if (!manager.hasListeners(PlayerElytraBoostEvent.class)
                || !(server.objects().entity(hook.projectile()) instanceof Firework firework)) {
            return;
        }
        var event =
                new PlayerElytraBoostEvent(
                        server.objects().player(hook.player()),
                        server.objects().mirror(hook.item()),
                        firework,
                        hand(hook.offHand()));
        event.setShouldConsume(hook.consume());
        manager.callEvent(event);
        hook.consume(event.shouldConsume());
        hook.cancelled(event.isCancelled());
    }

    void onReadyArrow(ReadyArrow hook) {
        if (!manager.hasListeners(PlayerReadyArrowEvent.class)) {
            return;
        }
        var event =
                new PlayerReadyArrowEvent(
                        server.objects().player(hook.player()),
                        server.items().stack(hook.bow()),
                        server.items().stack(hook.arrow()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onLoadCrossbow(CrossbowLoad hook) {
        if (!manager.hasListeners(EntityLoadCrossbowEvent.class)
                || !(server.objects().entity(hook.entity()) instanceof LivingEntity entity)) {
            return;
        }
        var event =
                new EntityLoadCrossbowEvent(
                        entity, server.items().stack(hook.crossbow()), hand(hook.offHand()));
        event.setConsumeItem(hook.consume());
        manager.callEvent(event);
        hook.consume(event.shouldConsumeItem());
        hook.cancelled(event.isCancelled());
    }

    void onBodyArrows(BodyArrows hook) {
        if (!manager.hasListeners(ArrowBodyCountChangeEvent.class)
                || !(server.objects().entity(hook.entity()) instanceof LivingEntity entity)) {
            return;
        }
        var event =
                new ArrowBodyCountChangeEvent(
                        entity, hook.oldCount(), hook.newCount(), hook.reset());
        manager.callEvent(event);
        hook.newCount(event.getNewAmount());
        hook.cancelled(event.isCancelled());
    }

    private static EquipmentSlot hand(boolean offHand) {
        return offHand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
    }
}
