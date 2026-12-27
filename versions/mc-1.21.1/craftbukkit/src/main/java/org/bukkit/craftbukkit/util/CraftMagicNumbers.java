// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The static conversions NMS-aware plugins use between {@link Material} and the game's items and
 * blocks (N2). A modded item or block maps to the placeholder material (ADR-020) and back through
 * its key only when the plugin holds the stack: {@code getItem(Material)} of the placeholder is the
 * vanilla item, never a modded one.
 */
public final class CraftMagicNumbers {

    private CraftMagicNumbers() {}

    private static CraftServer server() {
        return (CraftServer) Bukkit.getServer();
    }

    /** The game item of a material; the air item for a material that is not an item. */
    public static Item getItem(Material material) {
        if (material == null || material.isLegacy()) {
            return net.minecraft.world.item.Items.AIR;
        }
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(server().items().keyOf(material)));
    }

    /** The game block of a material; air for a material that is not a block. */
    public static Block getBlock(Material material) {
        if (material == null || material.isLegacy()) {
            return net.minecraft.world.level.block.Blocks.AIR;
        }
        return BuiltInRegistries.BLOCK.get(
                ResourceLocation.parse(server().items().keyOf(material)));
    }

    /**
     * The pre-1.13 data byte of a state. Eris has no flattening tables, so this refuses; the method
     * is here because ProtocolLib's {@code WrappedBlockData} looks it up (build 133 signature) when
     * the class initialises and fails altogether without it.
     */
    public static byte toLegacyData(BlockState state) {
        throw new UnsupportedOperationException("Legacy block data is not supported in Eris");
    }

    /** The state of a material and a pre-1.13 data byte; refused like {@link #toLegacyData}. */
    public static BlockState getBlock(Material material, byte data) {
        throw new UnsupportedOperationException("Legacy block data is not supported in Eris");
    }

    /** The material of a game item; the placeholder for a modded item, air for none. */
    public static Material getMaterial(Item item) {
        return server().items().materialOf(BuiltInRegistries.ITEM.getKey(item).toString());
    }

    /** The material of a game block; the placeholder for a modded block. */
    public static Material getMaterial(Block block) {
        return server().items().materialOf(BuiltInRegistries.BLOCK.getKey(block).toString());
    }
}
