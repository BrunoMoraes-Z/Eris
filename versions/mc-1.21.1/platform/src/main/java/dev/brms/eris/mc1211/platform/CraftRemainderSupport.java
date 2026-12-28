// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

/**
 * The remaining items of a craft that no recipe backs (ADR-070 track F0). Only a plugin can offer
 * such a result; the game then answers with the grid's own stacks, which {@code ResultSlot#onTake}
 * grows by their own count, duplicating them.
 */
public final class CraftRemainderSupport {

    private CraftRemainderSupport() {}

    /**
     * {@code remaining} without the stacks that are the grid's own, if no recipe matches {@code
     * input}; otherwise {@code remaining} itself. A matching recipe may hand an input stack back,
     * and that stays as the game has it.
     */
    public static NonNullList<ItemStack> withoutGridStacks(
            NonNullList<ItemStack> remaining, CraftingInput input, Level level) {
        if (!holdsGridStack(remaining, input)
                || level.getRecipeManager()
                        .getRecipeFor(RecipeType.CRAFTING, input, level)
                        .isPresent()) {
            return remaining;
        }
        NonNullList<ItemStack> kept = NonNullList.withSize(remaining.size(), ItemStack.EMPTY);
        for (int index = 0; index < remaining.size(); index++) {
            if (!isGridStack(remaining, input, index)) {
                kept.set(index, remaining.get(index));
            }
        }
        return kept;
    }

    private static boolean holdsGridStack(NonNullList<ItemStack> remaining, CraftingInput input) {
        for (int index = 0; index < remaining.size(); index++) {
            if (isGridStack(remaining, input, index)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isGridStack(
            NonNullList<ItemStack> remaining, CraftingInput input, int index) {
        ItemStack stack = remaining.get(index);
        return !stack.isEmpty() && index < input.size() && stack == input.getItem(index);
    }
}
