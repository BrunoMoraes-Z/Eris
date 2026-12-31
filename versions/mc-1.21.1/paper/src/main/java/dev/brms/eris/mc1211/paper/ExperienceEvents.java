// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.ExperienceOrbMergeEvent;
import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockExperience;
import dev.brms.eris.bridge.ExperienceCooldown;
import dev.brms.eris.bridge.ExperienceGain;
import dev.brms.eris.bridge.ExperiencePickup;
import dev.brms.eris.bridge.ItemMend;
import dev.brms.eris.bridge.LevelChange;
import dev.brms.eris.bridge.OrbMerge;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockExpEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerExpCooldownChangeEvent;
import org.bukkit.event.player.PlayerItemMendEvent;
import org.bukkit.event.player.PlayerLevelChangeEvent;
import org.bukkit.inventory.EquipmentSlot;

/** The experience events (ADR-071 track X1). */
final class ExperienceEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ExperienceEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private ExperienceOrb orb(dev.brms.eris.bridge.EntityBridge orb) {
        Entity entity = server.objects().entity(orb);
        return entity instanceof ExperienceOrb experience ? experience : null;
    }

    void onPickup(ExperiencePickup hook) {
        if (!manager.hasListeners(PlayerPickupExperienceEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        ExperienceOrb orb = orb(hook.orb());
        if (player == null || orb == null) {
            return;
        }
        PlayerPickupExperienceEvent event = new PlayerPickupExperienceEvent(player, orb);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onGain(ExperienceGain hook) {
        if (!manager.hasListeners(PlayerExpChangeEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        ExperienceOrb orb = orb(hook.orb());
        if (player == null || orb == null) {
            return;
        }
        PlayerExpChangeEvent event = new PlayerExpChangeEvent(player, orb, hook.amount());
        manager.callEvent(event);
        hook.amount(event.getAmount());
    }

    void onLevel(LevelChange hook) {
        if (!manager.hasListeners(PlayerLevelChangeEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        if (player != null) {
            manager.callEvent(new PlayerLevelChangeEvent(player, hook.oldLevel(), hook.newLevel()));
        }
    }

    void onCooldown(ExperienceCooldown hook) {
        if (!manager.hasListeners(PlayerExpCooldownChangeEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        if (player == null) {
            return;
        }
        PlayerExpCooldownChangeEvent event =
                new PlayerExpCooldownChangeEvent(
                        player,
                        hook.ticks(),
                        PlayerExpCooldownChangeEvent.ChangeReason.valueOf(hook.reason().name()));
        manager.callEvent(event);
        hook.ticks(event.getNewCooldown());
    }

    void onMend(ItemMend hook) {
        if (!manager.hasListeners(PlayerItemMendEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        ExperienceOrb orb = orb(hook.orb());
        if (player == null || orb == null) {
            return;
        }
        PlayerItemMendEvent event =
                new PlayerItemMendEvent(
                        player,
                        server.objects().mirror(hook.item()),
                        slot(hook.slot()),
                        orb,
                        hook.repair(),
                        hook.consumedExperience());
        manager.callEvent(event);
        hook.repair(event.getRepairAmount());
        hook.cancelled(event.isCancelled());
    }

    void onOrbMerge(OrbMerge hook) {
        if (!manager.hasListeners(ExperienceOrbMergeEvent.class)) {
            return;
        }
        ExperienceOrb target = orb(hook.target());
        ExperienceOrb source = orb(hook.source());
        if (target == null || source == null) {
            return;
        }
        ExperienceOrbMergeEvent event = new ExperienceOrbMergeEvent(target, source);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onBlockExperience(BlockExperience hook) {
        if (!manager.hasListeners(BlockExpEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.block().worldKey());
        if (world == null) {
            return;
        }
        BlockCoord pos = hook.block().pos();
        BlockExpEvent event =
                new BlockExpEvent(world.getBlockAt(pos.x(), pos.y(), pos.z()), hook.amount());
        manager.callEvent(event);
        hook.amount(event.getExpToDrop());
    }

    private static EquipmentSlot slot(dev.brms.eris.bridge.EquipmentSlotKind slot) {
        return switch (slot) {
            case MAIN_HAND -> EquipmentSlot.HAND;
            case OFF_HAND -> EquipmentSlot.OFF_HAND;
            case FEET -> EquipmentSlot.FEET;
            case LEGS -> EquipmentSlot.LEGS;
            case CHEST -> EquipmentSlot.CHEST;
            case HEAD -> EquipmentSlot.HEAD;
        };
    }
}
