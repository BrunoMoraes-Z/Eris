// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.SmithingInventory;

/** A smithing table's inventory: template, equipment, addition and the result. */
public interface SmithingSlots extends SmithingInventory, ResultStation {

    InventoryBridge bridge();

    @Override
    default ItemStack getResult() {
        return getItem(3);
    }

    @Override
    default void setResult(ItemStack stack) {
        setItem(3, stack);
    }

    /** Null without a recipe; Eris has no Bukkit view of the game's recipes yet. */
    @Override
    default Recipe getRecipe() {
        if (bridge().recipeKey().isEmpty()) {
            return null;
        }
        throw Unsupported.method("SmithingInventory#getRecipe()");
    }
}
