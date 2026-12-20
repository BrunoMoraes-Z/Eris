// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * The M3 (N2) steps of the NMS fixture, in a class of their own: the JVM verifies a class when it
 * loads it, and a method that passes a Minecraft {@code Item} where an {@code ItemLike} is expected
 * makes the verifier load Minecraft classes. Kept apart, {@link NmsProbe} still loads for an
 * ungranted plugin and each step reports its own error (the ungranted control).
 */
final class NmsItemsProbe {

    private NmsItemsProbe() {}

    /**
     * M3 (N2): {@code CraftItemStack} conversions, a mirror of a live game stack, the player's
     * {@code CraftInventoryPlayer} and {@code CraftMagicNumbers}.
     */
    @SuppressWarnings("deprecation")
    static String items(Player player) {
        org.bukkit.inventory.ItemStack bukkit =
                new org.bukkit.inventory.ItemStack(org.bukkit.Material.DIAMOND_SWORD, 2);
        bukkit.editMeta(meta -> meta.setDisplayName("Probe"));
        net.minecraft.world.item.ItemStack nms =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(bukkit);
        boolean type = nms.is(net.minecraft.world.item.Items.DIAMOND_SWORD) && nms.getCount() == 2;
        boolean name = nms.getHoverName().getString().equals("Probe");
        org.bukkit.inventory.ItemStack back =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitCopy(nms);
        boolean same = back.equals(bukkit);
        org.bukkit.craftbukkit.inventory.CraftItemStack mirror =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asCraftMirror(nms);
        mirror.setAmount(5);
        boolean mirrored = nms.getCount() == 5;
        net.minecraft.world.entity.player.Inventory handle =
                ((org.bukkit.craftbukkit.inventory.CraftInventoryPlayer) player.getInventory())
                        .getInventory();
        boolean inventory = handle == ((CraftPlayer) player).getHandle().getInventory();
        boolean numbers =
                org.bukkit.craftbukkit.util.CraftMagicNumbers.getItem(org.bukkit.Material.DIAMOND)
                                == net.minecraft.world.item.Items.DIAMOND
                        && org.bukkit.craftbukkit.util.CraftMagicNumbers.getMaterial(
                                        net.minecraft.world.item.Items.DIAMOND)
                                == org.bukkit.Material.DIAMOND
                        && org.bukkit.craftbukkit.util.CraftMagicNumbers.getBlock(
                                        org.bukkit.Material.STONE)
                                == net.minecraft.world.level.block.Blocks.STONE;
        return type
                + "/"
                + name
                + "/"
                + same
                + "/"
                + mirrored
                + "/"
                + inventory
                + "/"
                + numbers
                + "/"
                + lossless();
    }

    /**
     * A game stack with typed custom data and a component that has no codec goes through a mirror
     * and an {@code editMeta} of the display name: everything else on the stack is unchanged.
     */
    private static boolean lossless() {
        net.minecraft.world.item.ItemStack stack =
                new net.minecraft.world.item.ItemStack(
                        net.minecraft.world.item.Items.DIAMOND_SWORD);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putByte("b", (byte) 1);
        tag.putLong("l", 7L);
        stack.set(
                net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
        stack.set(
                net.minecraft.core.component.DataComponents.CREATIVE_SLOT_LOCK,
                net.minecraft.util.Unit.INSTANCE);
        net.minecraft.world.item.ItemStack before = stack.copy();
        org.bukkit.craftbukkit.inventory.CraftItemStack mirror =
                org.bukkit.craftbukkit.inventory.CraftItemStack.asCraftMirror(stack);
        mirror.editMeta(
                meta -> meta.displayName(net.kyori.adventure.text.Component.text("Renamed")));
        boolean renamed = stack.getHoverName().getString().equals("Renamed");
        stack.remove(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        return renamed && net.minecraft.world.item.ItemStack.matches(before, stack);
    }
}
