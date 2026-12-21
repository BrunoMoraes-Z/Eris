// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockDropItems;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.Vec3d;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * The Bukkit events behind the block hooks (ADR-022). Each handler checks for a listener before it
 * builds anything.
 *
 * <p>Known differences from Paper: events fire for real players only (fake players and machines
 * wait for ADR-016's policy API); {@code BlockPlaceEvent} fires after the game placed the block and
 * a cancel restores it, where Paper fires before; {@code BlockMultiPlaceEvent} is a plain {@code
 * BlockPlaceEvent} at the first position; {@code getBlockAgainst} is found among the six neighbours
 * by state; {@code BlockDropItemEvent} lists drops that are not entities yet (see {@link
 * ErisDropItem}), fires for a creative or wrong-tool break after the block is gone with an empty
 * list, and a plugin adds an item to its list only through {@code World#dropItem}, which is already
 * in the world: an item that is not one of the listed drops is left alone.
 */
final class BlockEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    BlockEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(String worldKey, int x, int y, int z) {
        ErisWorld world = server.objects().worldByKey(worldKey);
        return world == null ? null : world.getBlockAt(x, y, z);
    }

    void onBreak(BlockBreak hook) {
        if (!manager.wants(BlockBreakEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Player player = server.objects().player(hook.player());
        if (block == null) {
            return;
        }
        BlockBreakEvent event = new BlockBreakEvent(block, player);
        event.setExpToDrop(hook.exp());
        event.setDropItems(hook.dropItems());
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled());
        hook.exp(event.getExpToDrop());
        hook.dropItems(event.isDropItems());
    }

    void onPlace(BlockPlace hook) {
        if (!manager.wants(BlockPlaceEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Block against = block(hook.worldKey(), hook.againstX(), hook.againstY(), hook.againstZ());
        Player player = server.objects().player(hook.player());
        if (block == null || against == null) {
            return;
        }
        ErisBlockState replaced =
                server.objects()
                        .blockState((ErisBlock) block, server.blocks().data(hook.replaced()), true);
        BlockPlaceEvent event =
                new BlockPlaceEvent(
                        block,
                        replaced,
                        against,
                        server.items().stack(hook.item()),
                        player,
                        true,
                        hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled() || !event.canBuild());
    }

    /**
     * ADR-027 section 6: cancel, item and velocity travel back to the platform, which honours the
     * velocity and same-type edits for projectile behaviours only.
     */
    void onDispense(BlockDispense hook) {
        if (!manager.wants(BlockDispenseEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.pos().x(), hook.pos().y(), hook.pos().z());
        if (block == null) {
            return;
        }
        Vec3d v = hook.velocity();
        BlockDispenseEvent event =
                new BlockDispenseEvent(
                        block,
                        server.items().stack(hook.item()),
                        new org.bukkit.util.Vector(v.x(), v.y(), v.z()));
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.setCancelled(event.isCancelled());
        hook.setItem(server.items().snapshotOf(event.getItem()));
        org.bukkit.util.Vector nv = event.getVelocity();
        hook.setVelocity(new Vec3d(nv.getX(), nv.getY(), nv.getZ()));
    }

    /**
     * ADR-031 Amendment B: {@code BlockDropItemEvent}. The listed items are index-bound {@link
     * ErisDropItem}s; after the dispatch the platform learns, per index, whether the plugins
     * removed the item (out of the list or {@code remove()}) or changed its stack, and whether they
     * cancelled the event.
     */
    void onDropItems(BlockDropItems hook) {
        if (!manager.wants(BlockDropItemEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Player player = server.objects().player(hook.player());
        if (block == null) {
            return;
        }
        ErisBlockState state =
                server.objects()
                        .blockState((ErisBlock) block, server.blocks().data(hook.state()), true);
        int size = hook.size();
        ErisDropItem[] drops = new ErisDropItem[size];
        List<Item> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            drops[i] =
                    new ErisDropItem(
                            server,
                            block.getWorld(),
                            hook.x() + 0.5,
                            hook.y() + 0.375,
                            hook.z() + 0.5,
                            server.items().stack(hook.original(i)));
            items.add(drops[i]);
        }
        BlockDropItemEvent event = new BlockDropItemEvent(block, state, player, items);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        for (int i = 0; i < size; i++) {
            ErisDropItem drop = drops[i];
            if (drop.removed() || !containsIdentity(items, drop)) {
                hook.remove(i);
                continue;
            }
            dev.brms.eris.bridge.ItemSnapshot now = server.items().snapshotOf(drop.stack());
            if (!now.equals(hook.original(i))) {
                hook.replace(i, now);
            }
        }
    }

    private static boolean containsIdentity(List<Item> items, Item item) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == item) {
                return true;
            }
        }
        return false;
    }
}
