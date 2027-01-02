// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LlamaInventory;

/** The inventory of a llama: its decoration (a carpet) is slot 1. */
public interface LlamaSlots extends LlamaInventory {

    @Override
    default ItemStack getSaddle() {
        return getItem(0);
    }

    @Override
    default void setSaddle(ItemStack saddle) {
        setItem(0, saddle);
    }

    @Override
    default ItemStack getDecor() {
        return getItem(1);
    }

    @Override
    default void setDecor(ItemStack decor) {
        setItem(1, decor);
    }
}
