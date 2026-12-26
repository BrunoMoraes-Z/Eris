// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;

/**
 * The mechanics of ADR-064 section 3 on NeoForge's block capture: what a growth changed is taken
 * back without anything hearing of it, the plugins are asked, and what is left is written.
 */
final class GrowthCapture {

    /** The flags of a change the capture did not see: the sapling the game removed first. */
    private static final int SAPLING_FLAGS = 3;

    /** One position: what was there before and what the game set. */
    record Change(
            BlockPos pos, BlockState oldState, CompoundTag oldTag, BlockSnapshot now, int flags) {}

    private GrowthCapture() {}

    /**
     * The positions that changed, each once, in the order the game first set them. {@code saplings}
     * held {@code sapling} before the game removed it, ahead of the capture.
     */
    static List<Change> changes(
            ServerLevel level,
            List<BlockSnapshot> captured,
            BlockState sapling,
            List<BlockPos> saplings) {
        Map<BlockPos, Change> first = new LinkedHashMap<>();
        for (BlockPos pos : saplings) {
            first.put(pos, new Change(pos, sapling, null, null, SAPLING_FLAGS));
        }
        for (BlockSnapshot snapshot : captured) {
            first.putIfAbsent(
                    snapshot.getPos(),
                    new Change(
                            snapshot.getPos(),
                            snapshot.getState(),
                            snapshot.getTag(),
                            null,
                            snapshot.getFlags()));
        }
        List<Change> changes = new ArrayList<>(first.size());
        for (Change change : first.values()) {
            BlockSnapshot now = BlockSnapshot.create(level.dimension(), level, change.pos());
            if (now.getState() != change.oldState()
                    || !Objects.equals(now.getTag(), change.oldTag())) {
                changes.add(
                        new Change(
                                change.pos(),
                                change.oldState(),
                                change.oldTag(),
                                now,
                                change.flags()));
            }
        }
        return changes;
    }

    static BlockChanges view(List<Change> changes) {
        List<BlockCoord> positions = new ArrayList<>(changes.size());
        for (Change change : changes) {
            BlockPos pos = change.pos();
            positions.add(new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
        }
        return new BlockChanges(positions, i -> McBlocks.format(changes.get(i).now().getState()));
    }

    /**
     * Runs {@code writes} with the capture on, so that no neighbour, client or point of interest
     * hears of them, and drops the snapshots they add.
     */
    private static void silently(ServerLevel level, Runnable writes) {
        boolean capturing = level.captureBlockSnapshots;
        int size = level.capturedBlockSnapshots.size();
        level.captureBlockSnapshots = true;
        try {
            writes.run();
        } finally {
            level.captureBlockSnapshots = capturing;
            level.capturedBlockSnapshots.subList(size, level.capturedBlockSnapshots.size()).clear();
        }
    }

    /** Puts the old blocks back. */
    static void revert(ServerLevel level, List<Change> changes) {
        silently(
                level,
                () -> {
                    boolean restoring = level.restoringBlockSnapshots;
                    level.restoringBlockSnapshots = true;
                    try {
                        for (int i = changes.size() - 1; i >= 0; i--) {
                            Change change = changes.get(i);
                            // A container the growth made is written again from its data: it
                            // must not spill its content now.
                            if (change.now().getState().getBlock() != change.oldState().getBlock()
                                    && change.now().getTag() != null) {
                                Clearable.tryClear(level.getBlockEntity(change.pos()));
                            }
                            level.setBlock(change.pos(), change.oldState(), change.flags());
                            if (change.oldTag() != null
                                    && level.getBlockEntity(change.pos()) != null) {
                                level.getBlockEntity(change.pos())
                                        .loadWithComponents(
                                                change.oldTag(), level.registryAccess());
                            }
                        }
                    } finally {
                        level.restoringBlockSnapshots = restoring;
                    }
                });
    }

    /**
     * Writes the changes that are left after the handlers. Returns the positions a handler removed:
     * those are not touched.
     */
    static Set<BlockPos> write(ServerLevel level, List<Change> changes, BlockChanges view) {
        Set<BlockPos> removed = new HashSet<>();
        silently(
                level,
                () -> {
                    for (int i = 0; i < changes.size(); i++) {
                        Change change = changes.get(i);
                        if (view != null && view.isRemoved(i)) {
                            removed.add(change.pos());
                            continue;
                        }
                        Optional<BlockState> edited =
                                view == null || view.replacement(i) == null
                                        ? Optional.empty()
                                        : McBlocks.parse(view.replacement(i));
                        BlockState state = edited.orElse(change.now().getState());
                        // The old content left the container when the game replaced it.
                        if (change.oldTag() != null
                                && state.getBlock() != change.oldState().getBlock()) {
                            Clearable.tryClear(level.getBlockEntity(change.pos()));
                        }
                        level.setBlock(change.pos(), state, change.flags());
                        if (edited.isEmpty()) {
                            change.now().restoreBlockEntity(level, change.pos());
                        }
                    }
                });
        return removed;
    }

    /**
     * Tells blocks, neighbours and clients of the captured changes, as NeoForge does after an
     * accepted placement ({@code CommonHooks#onPlaceItemIntoWorld}).
     */
    static void announce(ServerLevel level, List<BlockSnapshot> captured) {
        for (BlockSnapshot snapshot : captured) {
            BlockPos pos = snapshot.getPos();
            BlockState now = level.getBlockState(pos);
            now.onPlace(level, pos, snapshot.getState(), false);
            level.markAndNotifyBlock(
                    pos, level.getChunkAt(pos), snapshot.getState(), now, snapshot.getFlags(), 512);
        }
    }
}
