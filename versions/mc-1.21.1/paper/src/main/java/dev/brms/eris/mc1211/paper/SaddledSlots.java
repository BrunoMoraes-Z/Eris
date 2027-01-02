// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.SaddledHorseInventory;

/** The inventory of a donkey, mule, camel, skeleton or zombie horse: the saddle is slot 0. */
public interface SaddledSlots extends SaddledHorseInventory {

    @Override
    default ItemStack getSaddle() {
        return getItem(0);
    }

    @Override
    default void setSaddle(ItemStack saddle) {
        setItem(0, saddle);
    }
}
