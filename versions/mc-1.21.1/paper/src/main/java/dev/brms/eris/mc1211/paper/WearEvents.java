// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemBreak;
import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Resurrect;
import dev.brms.eris.bridge.Riptide;
import dev.brms.eris.bridge.ShieldDisable;
import io.papermc.paper.event.entity.EntityDamageItemEvent;
import io.papermc.paper.event.player.PlayerItemCooldownEvent;
import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;

/** The wear and totem events (ADR-071 track I2). */
final class WearEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    WearEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private LivingEntity living(dev.brms.eris.bridge.LivingEntityBridge bridge) {
        Entity entity = server.objects().entity(bridge);
        return entity instanceof LivingEntity living ? living : null;
    }

    void onDamage(ItemDamage hook) {
        if (hook.entity() instanceof PlayerBridge bridge) {
            if (!manager.hasListeners(PlayerItemDamageEvent.class)) {
                return;
            }
            Player player = server.objects().player(bridge);
            if (player == null) {
                return;
            }
            PlayerItemDamageEvent event =
                    new PlayerItemDamageEvent(
                            player,
                            server.objects().mirror(hook.item()),
                            hook.damage(),
                            hook.originalDamage());
            manager.callEvent(event);
            hook.damage(event.getDamage());
            hook.cancelled(event.isCancelled());
            return;
        }
        if (!manager.hasListeners(EntityDamageItemEvent.class)) {
            return;
        }
        LivingEntity entity = living(hook.entity());
        if (entity == null) {
            return;
        }
        EntityDamageItemEvent event =
                new EntityDamageItemEvent(
                        entity, server.objects().mirror(hook.item()), hook.damage());
        manager.callEvent(event);
        hook.damage(event.getDamage());
        hook.cancelled(event.isCancelled());
    }

    void onBreak(ItemBreak hook) {
        if (!manager.hasListeners(PlayerItemBreakEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        if (player != null) {
            manager.callEvent(new PlayerItemBreakEvent(player, server.items().stack(hook.item())));
        }
    }

    void onCooldown(ItemCooldown hook) {
        if (!manager.hasListeners(PlayerItemCooldownEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        if (player == null) {
            return;
        }
        PlayerItemCooldownEvent event =
                new PlayerItemCooldownEvent(
                        player, server.items().materialOf(hook.itemKey()), hook.ticks());
        manager.callEvent(event);
        hook.ticks(event.getCooldown());
        hook.cancelled(event.isCancelled());
    }

    void onShieldDisable(ShieldDisable hook) {
        if (!manager.hasListeners(PlayerShieldDisableEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Entity damager = server.objects().entity(hook.damager());
        if (player == null || damager == null) {
            return;
        }
        PlayerShieldDisableEvent event =
                new PlayerShieldDisableEvent(player, damager, hook.ticks());
        manager.callEvent(event);
        hook.ticks(event.getCooldown());
        hook.cancelled(event.isCancelled());
    }

    void onRiptide(Riptide hook) {
        if (!manager.hasListeners(PlayerRiptideEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        if (player != null) {
            manager.callEvent(
                    new PlayerRiptideEvent(
                            player,
                            server.items().stack(hook.item()),
                            new Vector(
                                    hook.velocity().x(),
                                    hook.velocity().y(),
                                    hook.velocity().z())));
        }
    }

    void onResurrect(Resurrect hook) {
        if (!manager.hasListeners(EntityResurrectEvent.class)) {
            return;
        }
        LivingEntity entity = living(hook.entity());
        if (entity == null) {
            return;
        }
        EquipmentSlot hand =
                hook.offHand()
                        .map(off -> off ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND)
                        .orElse(null);
        EntityResurrectEvent event = new EntityResurrectEvent(entity, hand);
        // Without a totem the event arrives cancelled, and a plugin may lift that.
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }
}
