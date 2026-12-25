// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisBlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;

/**
 * The {@code BlockState} snapshot of a server with the CraftBukkit facade (ADR-012, N2): the
 * position and level the snapshot was taken at, and the game state it holds. Of the tile-entity
 * state, sign text and pending loot are captured ({@link CraftSign}, {@link CraftChest}, {@link
 * CraftLootableState}, all of them instances of this class, ADR-022 Amendment E).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftBlockState extends ErisBlockState {

    private final CraftBlock block;
    private volatile int flag = 3;

    public CraftBlockState(CraftBlock block, ErisBlockData data, boolean placed) {
        super(block, data, placed);
        this.block = block;
    }

    /** The level of the snapshot. */
    public LevelAccessor getWorldHandle() {
        return ((CraftWorld) block.getWorld()).getHandle();
    }

    /** The position of the snapshot. */
    public BlockPos getPosition() {
        return block.getPosition();
    }

    /** Replaces the held game state (Paper: {@code setData(BlockState)}). */
    public void setData(BlockState state) {
        setBlockData(CraftBlockData.fromData(state));
    }

    /**
     * The update flags of the snapshot (Paper: {@code flag}, default 3). Kept for the plugin that
     * reads them back; {@link #update(boolean)} applies the snapshot with the binding's physics
     * switch, not with these bits (known gap).
     */
    public int getFlag() {
        return flag;
    }

    public void setFlag(int flag) {
        this.flag = flag;
    }

    /** The game state the snapshot holds. */
    public BlockState getHandle() {
        // Every data of a server with the facade is a CraftBlockData, the typed ones included.
        return ((CraftBlockData) getBlockData()).getState();
    }
}
