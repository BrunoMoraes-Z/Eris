// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CookingKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/** A cooking recipe, a mod's subclass included, as plain values for the event it is shown in. */
final class McCookingRecipes {

    private McCookingRecipes() {}

    /** Null when the recipe is not a cooking recipe. */
    @Nullable
    static RecipeInfo.Cooking info(
            ErisGameBridge bridge, ServerLevel level, RecipeHolder<?> holder, ItemStack input) {
        if (!(holder.value() instanceof AbstractCookingRecipe recipe)) {
            return null;
        }
        ItemStack result = recipe.getResultItem(level.registryAccess());
        if (result.isEmpty()) {
            // A recipe whose code decides the result names none of its own.
            result = recipe.assemble(new SingleRecipeInput(input), level.registryAccess());
        }
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        List<ItemSnapshot> choices = new ArrayList<>();
        boolean exact = false;
        if (!ingredients.isEmpty()) {
            Ingredient ingredient = ingredients.get(0);
            exact = !ingredient.isSimple();
            for (ItemStack choice : ingredient.getItems()) {
                choices.add(bridge.itemCodec().snapshot(choice));
            }
        }
        return new RecipeInfo.Cooking(
                holder.id().toString(),
                recipe.getGroup(),
                recipe.category().name(),
                bridge.itemCodec().snapshot(result),
                kind(recipe.getType()),
                new RecipeInfo.Ingredient(choices, exact),
                recipe.getExperience(),
                recipe.getCookingTime());
    }

    /** A mod's own cooking type is shown as a furnace recipe. */
    private static CookingKind kind(RecipeType<?> type) {
        if (type == RecipeType.BLASTING) {
            return CookingKind.BLASTING;
        }
        if (type == RecipeType.SMOKING) {
            return CookingKind.SMOKING;
        }
        if (type == RecipeType.CAMPFIRE_COOKING) {
            return CookingKind.CAMPFIRE;
        }
        return CookingKind.FURNACE;
    }
}
