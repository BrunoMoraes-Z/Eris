// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;

/** The named slots of a furnace's inventory, shared with the CraftBukkit facade. */
public interface FurnaceSlots extends FurnaceInventory {

    @Override
    default ItemStack getSmelting() {
        return getItem(0);
    }

    @Override
    default ItemStack getFuel() {
        return getItem(1);
    }

    @Override
    default ItemStack getResult() {
        return getItem(2);
    }

    @Override
    default void setSmelting(ItemStack stack) {
        setItem(0, stack);
    }

    @Override
    default void setFuel(ItemStack stack) {
        setItem(1, stack);
    }

    @Override
    default void setResult(ItemStack stack) {
        setItem(2, stack);
    }

    @Override
    default boolean isFuel(ItemStack stack) {
        throw Unsupported.method("FurnaceInventory#isFuel(ItemStack)");
    }

    @Override
    default boolean canSmelt(ItemStack stack) {
        throw Unsupported.method("FurnaceInventory#canSmelt(ItemStack)");
    }
}
