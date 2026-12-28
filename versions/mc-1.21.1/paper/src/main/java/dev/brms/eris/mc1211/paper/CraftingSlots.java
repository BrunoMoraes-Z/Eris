// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

/** A crafting table's inventory: the result in slot 0, then the grid. Shared with the facade. */
public interface CraftingSlots extends CraftingInventory {

    InventoryBridge bridge();

    @Override
    default ItemStack getResult() {
        return getItem(0);
    }

    @Override
    default void setResult(ItemStack stack) {
        setItem(0, stack);
    }

    @Override
    default ItemStack[] getMatrix() {
        ItemStack[] matrix = new ItemStack[getSize() - 1];
        for (int i = 0; i < matrix.length; i++) {
            matrix[i] = getItem(i + 1);
        }
        return matrix;
    }

    @Override
    default void setMatrix(ItemStack[] contents) {
        int length = getSize() - 1;
        Preconditions.checkArgument(
                contents.length <= length,
                "Invalid inventory size (%s); expected %s or less",
                contents.length,
                length);
        for (int i = 0; i < length; i++) {
            setItem(i + 1, i < contents.length ? contents[i] : null);
        }
    }

    /** Null without a recipe; Eris has no Bukkit view of the game's recipes yet. */
    @Override
    default Recipe getRecipe() {
        if (bridge().recipeKey().isEmpty()) {
            return null;
        }
        throw Unsupported.method("CraftingInventory#getRecipe()");
    }
}
