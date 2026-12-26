// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityShear;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerFish;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.event.block.BlockShearEntityEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the shearing and fishing hooks (ADR-043 sections 6 and 7). Each handler
 * checks for a listener before it builds anything, and writes back only what a plugin changed. The
 * constructor arguments are those of Paper build 133 (verified with {@code javap}).
 */
final class ShearFishEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ShearFishEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onShear(EntityShear hook) {
        if (hook.player().isPresent()) {
            byPlayer(hook);
        } else {
            byDispenser(hook);
        }
    }

    private void byPlayer(EntityShear hook) {
        if (!manager.hasListeners(PlayerShearEntityEvent.class)) {
            return;
        }
        List<ItemSnapshot> before = hook.drops();
        PlayerShearEntityEvent event =
                new PlayerShearEntityEvent(
                        server.objects().player(hook.player().get()),
                        server.objects().entity(hook.entity()),
                        server.items().stack(hook.tool()),
                        hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND,
                        stacks(before));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        writeDrops(hook, before, event.getDrops());
    }

    private void byDispenser(EntityShear hook) {
        if (!manager.hasListeners(BlockShearEntityEvent.class)) {
            return;
        }
        var ref = hook.dispenser().orElseThrow();
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        if (world == null) {
            return;
        }
        Block dispenser = world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
        List<ItemSnapshot> before = hook.drops();
        BlockShearEntityEvent event =
                new BlockShearEntityEvent(
                        dispenser,
                        server.objects().entity(hook.entity()),
                        server.items().stack(hook.tool()),
                        stacks(before));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        writeDrops(hook, before, event.getDrops());
    }

    private List<ItemStack> stacks(List<ItemSnapshot> snapshots) {
        List<ItemStack> stacks = new ArrayList<>(snapshots.size());
        for (ItemSnapshot snapshot : snapshots) {
            stacks.add(server.items().stack(snapshot));
        }
        return stacks;
    }

    /** Compares content: a plugin may replace the list, edit it or change a stack in place. */
    private void writeDrops(EntityShear hook, List<ItemSnapshot> before, List<ItemStack> after) {
        List<ItemSnapshot> now = new ArrayList<>(after.size());
        for (ItemStack stack : after) {
            now.add(server.items().snapshotOf(stack));
        }
        if (!now.equals(before)) {
            hook.drops(now);
        }
    }

    void onFish(PlayerFish hook) {
        if (!manager.hasListeners(PlayerFishEvent.class)) {
            return;
        }
        Entity caught = hook.caught().map(server.objects()::entity).orElse(null);
        EquipmentSlot hand =
                hook.hand()
                        .map(kind ->
                                kind == EquipmentSlotKind.OFF_HAND
                                        ? EquipmentSlot.OFF_HAND
                                        : EquipmentSlot.HAND)
                        .orElse(null);
        PlayerFishEvent event =
                new PlayerFishEvent(
                        server.objects().player(hook.player()),
                        caught,
                        (FishHook) server.objects().entity(hook.hook()),
                        hand,
                        PlayerFishEvent.State.valueOf(hook.state().name()));
        int experience = hook.experience();
        event.setExpToDrop(experience);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        } else if (event.getExpToDrop() != experience) {
            hook.experience(event.getExpToDrop());
        }
    }
}
