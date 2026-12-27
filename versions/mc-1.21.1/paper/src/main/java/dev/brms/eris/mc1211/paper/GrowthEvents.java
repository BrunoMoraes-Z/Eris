// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFade;
import dev.brms.eris.bridge.BlockGrow;
import dev.brms.eris.bridge.LeavesDecay;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.LeavesDecayEvent;

/**
 * {@code BlockGrowEvent}, {@code BlockFadeEvent} and {@code LeavesDecayEvent} (ADR-064). The state
 * of the two first is built only when a plugin asks for it, as the fluid events do.
 */
final class GrowthEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    GrowthEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(String worldKey, BlockCoord at) {
        ErisWorld world = server.objects().worldByKey(worldKey);
        return world == null ? null : world.getBlockAt(at.x(), at.y(), at.z());
    }

    private ErisBlockState state(Block block, String data) {
        return server.objects().blockState((ErisBlock) block, server.blocks().data(data), true);
    }

    /** The new state is written back only when a plugin read it and left it different. */
    void onGrow(BlockGrow hook) {
        if (!manager.hasListeners(BlockGrowEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        GrowEvent event = new GrowEvent(block, hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        if (event.state != null) {
            String now = ((ErisBlockData) event.state.getBlockData()).state();
            if (!now.equals(event.built)) {
                hook.newState(now);
            }
        }
    }

    /** An edit of the state is ignored, as Paper ignores it everywhere but in one fire path. */
    void onFade(BlockFade hook) {
        if (!manager.hasListeners(BlockFadeEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        FadeEvent event = new FadeEvent(block, hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onLeavesDecay(LeavesDecay hook) {
        if (!manager.hasListeners(LeavesDecayEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        LeavesDecayEvent event = new LeavesDecayEvent(block);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    private final class GrowEvent extends BlockGrowEvent {

        private final BlockGrow hook;
        private ErisBlockState state;
        private String built;

        GrowEvent(Block block, BlockGrow hook) {
            super(block, null);
            this.hook = hook;
        }

        @Override
        public BlockState getNewState() {
            if (state == null) {
                state = state(getBlock(), hook.newState());
                built = ((ErisBlockData) state.getBlockData()).state();
            }
            return state;
        }

        @Override
        public String getEventName() {
            return "BlockGrowEvent";
        }
    }

    private final class FadeEvent extends BlockFadeEvent {

        private final BlockFade hook;
        private ErisBlockState state;

        FadeEvent(Block block, BlockFade hook) {
            super(block, null);
            this.hook = hook;
        }

        @Override
        public BlockState getNewState() {
            if (state == null) {
                state = state(getBlock(), hook.newState());
            }
            return state;
        }

        @Override
        public String getEventName() {
            return "BlockFadeEvent";
        }
    }
}
