// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;

/**
 * The factory of block states. Of Paper's {@code CraftBlockStates} only the snapshots of a level
 * and a position are provided (the members {@code BlockStateListPopulator} and the block-state
 * lists of WorldEdit's adapters use). Every state a facade block answers is a {@link
 * CraftBlockState}, the typed ones included.
 */
public final class CraftBlockStates {

    private CraftBlockStates() {}

    /** The snapshot of the block at a position, with the default flags. */
    public static CraftBlockState getBlockState(LevelAccessor level, BlockPos pos) {
        return (CraftBlockState) CraftBlock.at(level, pos).getState();
    }

    /** The snapshot of the block at a position, with the given update flags. */
    public static CraftBlockState getBlockState(LevelAccessor level, BlockPos pos, int flags) {
        CraftBlockState state = getBlockState(level, pos);
        state.setFlag(flags);
        return state;
    }
}
