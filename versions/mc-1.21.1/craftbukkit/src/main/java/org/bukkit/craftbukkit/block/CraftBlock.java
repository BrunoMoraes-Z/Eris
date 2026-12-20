// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlock;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ErisWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftWorld;

/**
 * The {@code Block} of a server with the CraftBukkit facade (ADR-012, N2). Plugins cast a {@code
 * Block} to this class to reach the game: {@link #getNMS()} is the live block state, {@link
 * #getPosition()} the position and {@link #getHandle()} the level (Paper 1.21.1 build 133: {@code
 * public LevelAccessor getHandle()}, {@code getNMS()}, {@code getPosition()}, static {@code
 * at(LevelAccessor, BlockPos)}, verified with {@code javap}). Everything else is the Eris
 * implementation it extends.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftBlock extends ErisBlock {

    private final BlockPos position;

    public CraftBlock(ErisServer server, ErisWorld world, int x, int y, int z) {
        super(server, world, x, y, z);
        this.position = new BlockPos(x, y, z);
    }

    /** Paper's public constructor: the block at a position of a level. */
    public CraftBlock(LevelAccessor level, BlockPos pos) {
        this((ErisServer) Bukkit.getServer(), worldOf(level), pos.getX(), pos.getY(), pos.getZ());
    }

    private static CraftWorld worldOf(LevelAccessor level) {
        ServerLevel server = ((net.minecraft.world.level.ServerLevelAccessor) level).getLevel();
        return (CraftWorld)
                Bukkit.getWorld(
                        org.bukkit.NamespacedKey.fromString(
                                server.dimension().location().toString()));
    }

    /** The block at a position of a level. */
    public static CraftBlock at(LevelAccessor level, BlockPos pos) {
        return (CraftBlock) worldOf(level).getBlockAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The level the block is in. */
    public LevelAccessor getHandle() {
        return ((CraftWorld) getWorld()).getHandle();
    }

    /** The position of the block. */
    public BlockPos getPosition() {
        return position;
    }

    /** The world wrapper of the block (Paper: {@code getCraftWorld}). */
    public CraftWorld getCraftWorld() {
        return (CraftWorld) getWorld();
    }

    /** The live fluid state at the position. */
    public net.minecraft.world.level.material.FluidState getNMSFluid() {
        return getNMS().getFluidState();
    }

    /** The live game state at the position. */
    public BlockState getNMS() {
        return ((CraftWorld) getWorld()).getHandle().getBlockState(position);
    }
}
