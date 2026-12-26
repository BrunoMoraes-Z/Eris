// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.ItemStack;

/** The named slots of a brewing stand's inventory, shared with the CraftBukkit facade. */
public interface BrewerSlots extends BrewerInventory {

    @Override
    default ItemStack getIngredient() {
        return getItem(3);
    }

    @Override
    default ItemStack getFuel() {
        return getItem(4);
    }

    @Override
    default void setIngredient(ItemStack stack) {
        setItem(3, stack);
    }

    @Override
    default void setFuel(ItemStack stack) {
        setItem(4, stack);
    }
}
