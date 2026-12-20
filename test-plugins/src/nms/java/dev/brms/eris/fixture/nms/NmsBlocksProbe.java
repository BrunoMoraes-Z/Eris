// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import org.bukkit.Material;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.craftbukkit.block.CraftBlockState;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;

/**
 * The M3 blocks-half (N2) steps of the NMS fixture, apart from {@link NmsProbe} for the same reason
 * as {@link NmsItemsProbe}: verifying this class loads Minecraft classes.
 */
final class NmsBlocksProbe {

    private NmsBlocksProbe() {}

    /**
     * {@code CraftBlock} reaches the live state and level, {@code CraftBlockData} converts both
     * ways with the game's own state, a state snapshot is a {@code CraftBlockState}, and {@code
     * CraftMagicNumbers} maps blocks.
     */
    static String blocks(Player player) {
        org.bukkit.block.Block block = player.getLocation().getBlock();
        net.minecraft.server.level.ServerLevel level = ((CraftWorld) player.getWorld()).getHandle();
        net.minecraft.core.BlockPos pos =
                new net.minecraft.core.BlockPos(block.getX(), block.getY(), block.getZ());
        boolean craft = block instanceof CraftBlock;
        boolean live =
                ((CraftBlock) block).getNMS() == level.getBlockState(pos)
                        && ((CraftBlock) block).getHandle() == level
                        && ((CraftBlock) block).getPosition().equals(pos);
        boolean at = CraftBlock.at(level, pos).equals(block);
        boolean toGame =
                ((CraftBlockData) Material.STONE.createBlockData()).getState()
                        == net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        boolean fromGame =
                CraftBlockData.fromData(
                                net.minecraft.world.level.block.Blocks.OAK_LOG
                                        .defaultBlockState()
                                        .setValue(
                                                net.minecraft.world.level.block.RotatedPillarBlock
                                                        .AXIS,
                                                net.minecraft.core.Direction.Axis.X))
                        .getAsString()
                        .equals("minecraft:oak_log[axis=x]");
        boolean state = block.getState() instanceof CraftBlockState;
        boolean numbers =
                org.bukkit.craftbukkit.util.CraftMagicNumbers.getMaterial(
                                net.minecraft.world.level.block.Blocks.STONE)
                        == Material.STONE;
        return craft + "/" + live + "/" + at + "/" + toGame + "/" + fromGame + "/" + state + "/"
                + numbers;
    }
}
