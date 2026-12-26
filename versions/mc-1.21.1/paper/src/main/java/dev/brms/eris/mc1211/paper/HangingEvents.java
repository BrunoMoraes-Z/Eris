// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.bridge.HangingPlace;
import dev.brms.eris.bridge.ObjectDamage;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the hanging and object-damage hooks (ADR-039 section 5). Each handler
 * checks for a listener before it builds anything. The damage events follow {@code
 * CraftEventFactory#handleEntityDamageEvent} of Paper build 133 (verified with {@code javap}): an
 * explosion without a damager is an {@code EntityDamageByBlockEvent} with a null block, one of
 * primed TNT is {@code BLOCK_EXPLOSION}, and only an armor stand takes damage set to zero as a
 * cancel.
 */
final class HangingEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    HangingEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onPlace(HangingPlace hook) {
        if (!manager.hasListeners(HangingPlaceEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Hanging hanging = server.objects().hanging(hook.entity());
        EquipmentSlot hand = hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        // The hook runs before the item is used up, and Paper hands out a copy.
        ItemStack held = player.getInventory().getItem(hand);
        ItemStack item = held == null ? null : held.clone();
        BlockCoord at = hook.support();
        Block support = world.getBlockAt(at.x(), at.y(), at.z());
        HangingPlaceEvent event =
                new HangingPlaceEvent(
                        hanging,
                        player,
                        support,
                        BlockFace.valueOf(hook.face().name()),
                        hand,
                        item);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            if (hanging instanceof ErisEntity refused) {
                refused.notAdded(); // the entity never enters the world
            }
        }
    }

    void onBreak(HangingBreak hook) {
        if (!manager.hasListeners(HangingBreakEvent.class)) {
            return;
        }
        Hanging hanging = server.objects().hanging(hook.entity());
        HangingBreakEvent.RemoveCause cause =
                HangingBreakEvent.RemoveCause.valueOf(hook.cause().name());
        HangingBreakEvent event =
                hook.remover().isPresent()
                        ? new HangingBreakByEntityEvent(
                                hanging, server.objects().entity(hook.remover().get()), cause)
                        : new HangingBreakEvent(hanging, cause);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    @SuppressWarnings("removal") // the DamageSource constructors need Bukkit's DamageSource builder
    void onObjectDamage(ObjectDamage hook) {
        if (!manager.hasListeners(EntityDamageEvent.class)) {
            return;
        }
        Entity victim = server.objects().entity(hook.victim());
        if (!(victim instanceof Hanging
                        || victim instanceof EnderCrystal
                        || victim instanceof ArmorStand)
                && server.items().bridge().entityItem(hook.victim()).isPresent()) {
            victim = server.objects().hanging(hook.victim()); // a mod's item frame
        }
        EntityDamageEvent event;
        if (hook.damager().isPresent()) {
            var damager = hook.damager().get();
            DamageCause cause = GameplayEvents.cause(hook.damageTypeKey(), true);
            if (cause == DamageCause.ENTITY_EXPLOSION
                    && "minecraft:tnt".equals(damager.typeKey())) {
                cause = DamageCause.BLOCK_EXPLOSION;
            }
            event =
                    new EntityDamageByEntityEvent(
                            server.objects().entity(damager), victim, cause, hook.amount());
        } else {
            DamageCause cause = GameplayEvents.cause(hook.damageTypeKey(), false);
            event =
                    cause == DamageCause.BLOCK_EXPLOSION
                            ? new EntityDamageByBlockEvent(
                                    (Block) null, victim, cause, hook.amount())
                            : new EntityDamageEvent(victim, cause, hook.amount());
        }
        manager.callEvent(event);
        if (event.isCancelled()
                || (event.getDamage() == 0
                        && "minecraft:armor_stand".equals(hook.victim().typeKey()))) {
            hook.cancelled(true);
        }
        if (!event.isCancelled()) {
            event.getEntity().setLastDamageCause(event);
        }
    }
}
