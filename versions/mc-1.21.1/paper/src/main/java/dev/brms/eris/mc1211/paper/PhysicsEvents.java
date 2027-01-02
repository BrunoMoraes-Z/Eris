// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockPhysics;
import dev.brms.eris.bridge.BlockRef;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.block.BlockPhysicsEvent;

/**
 * {@code BlockPhysicsEvent} (ADR-071 track H1). It runs for every neighbour update while a plugin
 * listens, so it builds no more than the event needs.
 */
final class PhysicsEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;
    // Server thread only. One data per state text: a plugin gets a clone from the event
    // (getChangedBlockData), never this object. Bounded by the number of block states.
    private final Map<String, BlockData> data = new HashMap<>();

    PhysicsEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onPhysics(BlockPhysics hook) {
        if (!manager.hasListeners(BlockPhysicsEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.block().worldKey());
        if (world == null) {
            return;
        }
        Block block = block(world, hook.block());
        BlockData changed = data.get(hook.changed());
        if (changed == null) {
            changed = server.blocks().data(hook.changed());
            data.put(hook.changed(), changed);
        }
        // The two blocks of an update are next to each other, so in one world.
        Block source = hook.source() == hook.block() ? block : block(world, hook.source());
        BlockPhysicsEvent event = new BlockPhysicsEvent(block, changed, source);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    private static Block block(ErisWorld world, BlockRef at) {
        BlockCoord pos = at.pos();
        return world.getBlockAt(pos.x(), pos.y(), pos.z());
    }
}
