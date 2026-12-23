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
        return craft
                + "/"
                + live
                + "/"
                + at
                + "/"
                + toGame
                + "/"
                + fromGame
                + "/"
                + state
                + "/"
                + numbers
                + "/"
                + facadeExtras(player, level, pos);
    }

    /**
     * {@code CraftBlockStates#getBlockState} on the blocks with a typed or lootable state (ADR-022
     * Amendment E): each must be a {@code CraftBlockState} that keeps its Bukkit interface. C is
     * {@code Chest}, S is {@code Sign}, L is {@code Lootable}.
     */
    @SuppressWarnings("deprecation") // the legacy sign lines, which every version has
    static String states(Player player) {
        return "chest:"
                + state(player, "minecraft:chest")
                + ",sign:"
                + state(player, "minecraft:oak_sign")
                + ",barrel:"
                + state(player, "minecraft:barrel");
    }

    @SuppressWarnings("deprecation")
    private static String state(Player player, String data) {
        org.bukkit.block.Block block = player.getLocation().getBlock().getRelative(0, 4, 0);
        org.bukkit.block.data.BlockData before = block.getBlockData();
        block.setBlockData(org.bukkit.Bukkit.createBlockData(data), false);
        try {
            net.minecraft.server.level.ServerLevel level =
                    ((CraftWorld) player.getWorld()).getHandle();
            net.minecraft.core.BlockPos pos =
                    new net.minecraft.core.BlockPos(block.getX(), block.getY(), block.getZ());
            CraftBlockState state =
                    org.bukkit.craftbukkit.block.CraftBlockStates.getBlockState(level, pos);
            boolean handle = state.getHandle() == level.getBlockState(pos);
            String kind =
                    (state instanceof org.bukkit.block.Chest ? "C" : "-")
                            + (state instanceof org.bukkit.block.Sign ? "S" : "-")
                            + (state instanceof org.bukkit.loot.Lootable ? "L" : "-");
            if (state instanceof org.bukkit.block.Sign sign) {
                sign.setLine(0, "eris");
                sign.update();
                kind +=
                        ((org.bukkit.block.Sign) block.getState()).getLine(0).equals("eris")
                                ? "W"
                                : "-";
            }
            if (state instanceof org.bukkit.block.Chest chest) {
                kind +=
                        chest.getLootTable() == null
                                        && chest.getInventory().getSize() == 27
                                        && chest.copy() instanceof CraftBlockState
                                ? "I"
                                : "-";
            }
            return kind + (handle ? "H" : "-");
        } catch (RuntimeException e) {
            return "ERR(" + e.getClass().getSimpleName() + ")";
        } finally {
            block.setBlockData(before, false);
        }
    }

    /**
     * The N2 round 2 members: the {@code worlds} map WorldEdit reads reflectively, {@code
     * CraftNamespacedKey}, the public {@code CraftBlock} constructor and a {@code
     * BlockStateListPopulator} that records a write, leaves the level alone until {@code
     * updateList}, then applies it.
     */
    private static boolean facadeExtras(
            Player player,
            net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos) {
        try {
            java.lang.reflect.Field field =
                    org.bukkit.craftbukkit.CraftServer.class.getDeclaredField("worlds");
            field.setAccessible(true);
            java.util.Map<?, ?> worlds = (java.util.Map<?, ?>) field.get(player.getServer());
            boolean map =
                    worlds.containsValue(player.getWorld())
                            && worlds.containsKey(
                                    player.getWorld().getName().toLowerCase(java.util.Locale.ROOT));

            boolean key =
                    org.bukkit.craftbukkit.util.CraftNamespacedKey.toMinecraft(
                                            org.bukkit.NamespacedKey.minecraft("stone"))
                                    .toString()
                                    .equals("minecraft:stone")
                            && org.bukkit.craftbukkit.util.CraftNamespacedKey.fromString("a:b")
                                    .toString()
                                    .equals("a:b");

            boolean ctor = new CraftBlock(level, pos).getNMS() == level.getBlockState(pos);

            net.minecraft.world.level.block.state.BlockState before = level.getBlockState(pos);
            net.minecraft.world.level.block.state.BlockState stone =
                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            org.bukkit.craftbukkit.util.BlockStateListPopulator populator =
                    new org.bukkit.craftbukkit.util.BlockStateListPopulator(level);
            boolean populated = false;
            try {
                populator.setBlock(pos, stone, 3);
                boolean recorded =
                        populator.getBlockState(pos) == stone
                                && level.getBlockState(pos) == before
                                && populator.getList().size() == 1
                                && populator.getBlocks().contains(pos);
                populator.updateList();
                populated = recorded && level.getBlockState(pos) == stone;
            } finally {
                CraftBlock.at(level, pos).setBlockData(CraftBlockData.fromData(before), false);
            }
            return map && key && ctor && populated && dummyAndOrder(level, pos);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The {@code DummyGeneratorAccess} answers that need registries, and the first-write order of
     * {@code updateList} with the last written state winning, on a live level.
     */
    private static boolean dummyAndOrder(
            net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
        net.minecraft.world.level.WorldGenLevel dummy =
                org.bukkit.craftbukkit.util.DummyGeneratorAccess.INSTANCE;
        boolean dummyOk =
                dummy.getBlockState(pos).isAir()
                        && dummy.getFluidState(pos).isEmpty()
                        && dummy.getBlockTicks().count() == 0
                        && dummy.getFluidTicks().count() == 0
                        && !dummy.setBlock(
                                pos,
                                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
                                3,
                                0);

        net.minecraft.core.BlockPos a = pos.above(2);
        net.minecraft.core.BlockPos b = pos.above(3);
        net.minecraft.world.level.block.state.BlockState beforeA = level.getBlockState(a);
        net.minecraft.world.level.block.state.BlockState beforeB = level.getBlockState(b);
        net.minecraft.world.level.block.state.BlockState stone =
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        net.minecraft.world.level.block.state.BlockState dirt =
                net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
        org.bukkit.craftbukkit.util.BlockStateListPopulator populator =
                new org.bukkit.craftbukkit.util.BlockStateListPopulator(level);
        try {
            populator.setBlock(b, stone, 3);
            populator.setBlock(a, stone, 3);
            populator.setBlock(a, dirt, 3);
            boolean order =
                    populator.getBlocks().stream().toList().equals(java.util.List.of(b, a))
                            && populator.getBlockState(a) == dirt
                            && level.getBlockState(a) == beforeA
                            && level.getBlockState(b) == beforeB;
            populator.updateList();
            return dummyOk
                    && order
                    && level.getBlockState(a) == dirt
                    && level.getBlockState(b) == stone;
        } finally {
            CraftBlock.at(level, a).setBlockData(CraftBlockData.fromData(beforeA), false);
            CraftBlock.at(level, b).setBlockData(CraftBlockData.fromData(beforeB), false);
        }
    }
}
