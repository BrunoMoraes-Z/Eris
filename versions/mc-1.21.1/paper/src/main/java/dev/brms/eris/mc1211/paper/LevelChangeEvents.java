// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CauldronChange;
import dev.brms.eris.bridge.FluidLevelChange;
import dev.brms.eris.bridge.MoistureChange;
import dev.brms.eris.bridge.SculkBloom;
import dev.brms.eris.bridge.SpongeAbsorb;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.block.MoistureChangeEvent;
import org.bukkit.event.block.SculkBloomEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;

/**
 * {@code CauldronLevelChangeEvent}, {@code MoistureChangeEvent}, {@code FluidLevelChangeEvent},
 * {@code SpongeAbsorbEvent} and {@code SculkBloomEvent} (ADR-071 track B4). What a plugin leaves in
 * the event's state is written back only when it differs from what was built.
 */
final class LevelChangeEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    LevelChangeEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    private ErisBlockState state(Block block, String data) {
        return server.objects().blockState((ErisBlock) block, server.blocks().data(data), true);
    }

    private static String data(BlockState state) {
        return ((ErisBlockData) state.getBlockData()).state();
    }

    void onCauldron(CauldronChange hook) {
        if (!manager.hasListeners(CauldronLevelChangeEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ErisBlockState state = state(block, hook.newState());
        String built = data(state);
        CauldronLevelChangeEvent event =
                new CauldronLevelChangeEvent(
                        block,
                        hook.entity().map(server.objects()::entity).orElse(null),
                        CauldronLevelChangeEvent.ChangeReason.valueOf(hook.reason().name()),
                        state);
        manager.callEvent(event);
        String left = data(event.getNewState());
        if (!left.equals(built)) {
            hook.newState(left);
        }
        hook.cancelled(event.isCancelled());
    }

    void onMoisture(MoistureChange hook) {
        if (!manager.hasListeners(MoistureChangeEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ErisBlockState state = state(block, hook.newState());
        String built = data(state);
        MoistureChangeEvent event = new MoistureChangeEvent(block, state);
        manager.callEvent(event);
        String left = data(event.getNewState());
        if (!left.equals(built)) {
            hook.newState(left);
        }
        hook.cancelled(event.isCancelled());
    }

    void onFluidLevel(FluidLevelChange hook) {
        if (!manager.hasListeners(FluidLevelChangeEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        org.bukkit.block.data.BlockData built = server.blocks().data(hook.newState());
        String text = ((ErisBlockData) built).state();
        FluidLevelChangeEvent event = new FluidLevelChangeEvent(block, built);
        manager.callEvent(event);
        String left = ((ErisBlockData) event.getNewData()).state();
        if (!left.equals(text)) {
            hook.newState(left);
        }
        hook.cancelled(event.isCancelled());
    }

    void onSculkBloom(SculkBloom hook) {
        if (!manager.hasListeners(SculkBloomEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        SculkBloomEvent event = new SculkBloomEvent(block, hook.charge());
        manager.callEvent(event);
        hook.charge(event.getCharge());
        hook.cancelled(event.isCancelled());
    }

    /**
     * The list is the plugins' to edit: a block they take out keeps its water, one they change is
     * set as changed. States a plugin adds have no place in {@link BlockChanges}.
     */
    void onSponge(SpongeAbsorb hook) {
        if (!manager.hasListeners(SpongeAbsorbEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        BlockChanges changes = hook.changes();
        int size = changes.size();
        ErisBlockState[] built = new ErisBlockState[size];
        String[] texts = new String[size];
        List<BlockState> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            BlockCoord at = changes.position(i);
            built[i] = state(block.getWorld().getBlockAt(at.x(), at.y(), at.z()), changes.state(i));
            texts[i] = data(built[i]);
            list.add(built[i]);
        }
        SpongeAbsorbEvent event = new SpongeAbsorbEvent(block, list);
        manager.callEvent(event);
        // By identity: a plugin may reorder the list or take entries out of it.
        Set<BlockState> kept = Collections.newSetFromMap(new IdentityHashMap<>(size));
        kept.addAll(event.getBlocks());
        for (int i = 0; i < size; i++) {
            if (!kept.contains(built[i])) {
                changes.remove(i);
            } else if (!data(built[i]).equals(texts[i])) {
                changes.replace(i, data(built[i]));
            }
        }
        hook.cancelled(event.isCancelled());
    }
}
