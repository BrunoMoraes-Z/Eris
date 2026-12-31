// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockBreakBlock;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.DispenseArmor;
import dev.brms.eris.bridge.DispenseLoot;
import dev.brms.eris.bridge.FailedDispense;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PreDispense;
import dev.brms.eris.bridge.VaultDisplay;
import io.papermc.paper.event.block.BlockBreakBlockEvent;
import io.papermc.paper.event.block.BlockFailedDispenseEvent;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.block.VaultDisplayItemEvent;
import org.bukkit.inventory.ItemStack;

/**
 * {@code BlockPreDispenseEvent}, {@code BlockFailedDispenseEvent}, {@code BlockDispenseArmorEvent},
 * {@code BlockDispenseLootEvent}, {@code VaultDisplayItemEvent} and {@code BlockBreakBlockEvent}
 * (ADR-071 track I5).
 */
final class DispenseEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    DispenseEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    private List<ItemStack> stacks(List<ItemSnapshot> items) {
        List<ItemStack> stacks = new ArrayList<>(items.size());
        for (ItemSnapshot item : items) {
            stacks.add(server.items().stack(item));
        }
        return stacks;
    }

    private List<ItemSnapshot> snapshots(List<ItemStack> stacks) {
        List<ItemSnapshot> items = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (stack != null) {
                items.add(server.items().snapshotOf(stack));
            }
        }
        return items;
    }

    void onPreDispense(PreDispense hook) {
        if (!manager.hasListeners(BlockPreDispenseEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event =
                new BlockPreDispenseEvent(block, server.items().stack(hook.item()), hook.slot());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onFailedDispense(FailedDispense hook) {
        if (!manager.hasListeners(BlockFailedDispenseEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event = new BlockFailedDispenseEvent(block);
        manager.callEvent(event);
        hook.effect(event.shouldPlayEffect());
    }

    /** It has the handler list of {@code BlockDispenseEvent}, whose listeners get it too. */
    void onDispenseArmor(DispenseArmor hook) {
        if (!manager.hasListeners(BlockDispenseArmorEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null
                || !(server.objects().entity(hook.target()) instanceof LivingEntity target)) {
            return;
        }
        var event = new BlockDispenseArmorEvent(block, server.items().stack(hook.item()), target);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        hook.item(server.items().snapshotOf(event.getItem()));
    }

    void onDispenseLoot(DispenseLoot hook) {
        if (!manager.hasListeners(BlockDispenseLootEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event =
                new BlockDispenseLootEvent(
                        hook.player().map(server.objects()::player).orElse(null),
                        block,
                        stacks(hook.items()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        hook.items(snapshots(event.getDispensedLoot()));
    }

    void onVaultDisplay(VaultDisplay hook) {
        if (!manager.hasListeners(VaultDisplayItemEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event = new VaultDisplayItemEvent(block, server.items().stack(hook.item()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        hook.item(server.items().snapshotOf(event.getDisplayItem()));
    }

    void onBreakByBlock(BlockBreakBlock hook) {
        if (!manager.hasListeners(BlockBreakBlockEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        Block source = block(hook.source());
        if (block == null || source == null) {
            return;
        }
        var event = new BlockBreakBlockEvent(block, source, stacks(hook.items()));
        event.setExpToDrop(hook.experience());
        manager.callEvent(event);
        hook.items(snapshots(event.getDrops()));
        hook.experience(event.getExpToDrop());
    }
}
