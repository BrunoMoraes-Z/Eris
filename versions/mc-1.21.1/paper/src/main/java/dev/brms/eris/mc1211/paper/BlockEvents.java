// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.Vec3d;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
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
 * by state.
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
}
