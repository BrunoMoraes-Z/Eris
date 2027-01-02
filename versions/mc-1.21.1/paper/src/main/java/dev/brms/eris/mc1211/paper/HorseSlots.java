// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.HorseInventory;
import org.bukkit.inventory.ItemStack;

/** The inventory of a horse, in Paper's layout: saddle, then armour. */
public interface HorseSlots extends HorseInventory, SaddledSlots {

    @Override
    default ItemStack getArmor() {
        return getItem(1);
    }

    @Override
    default void setArmor(ItemStack armor) {
        setItem(1, armor);
    }
}
