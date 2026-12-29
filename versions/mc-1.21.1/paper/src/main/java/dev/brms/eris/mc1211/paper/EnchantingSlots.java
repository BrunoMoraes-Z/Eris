// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.EnchantingInventory;
import org.bukkit.inventory.ItemStack;

/** An enchanting table's inventory: the item and the lapis. */
public interface EnchantingSlots extends EnchantingInventory {

    @Override
    default ItemStack getItem() {
        return getItem(0);
    }

    @Override
    default void setItem(ItemStack stack) {
        setItem(0, stack);
    }

    @Override
    default ItemStack getSecondary() {
        return getItem(1);
    }

    @Override
    default void setSecondary(ItemStack stack) {
        setItem(1, stack);
    }
}
