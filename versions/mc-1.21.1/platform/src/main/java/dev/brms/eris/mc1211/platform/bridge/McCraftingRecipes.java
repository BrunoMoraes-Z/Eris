// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeDirectory;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/**
 * Crafting recipes by key, which {@code CrafterCraftEvent} shows (ADR-071 I7). Only the lookup of
 * one crafting recipe: the listing and the other types are ADR-069 track 3, so {@link #all} stays
 * empty. A mod's own crafting class is a special recipe.
 */
final class McCraftingRecipes implements RecipeDirectory {

    private final ErisGameBridge bridge;

    McCraftingRecipes(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public List<RecipeInfo> all() {
        return List.of();
    }

    @Override
    public Optional<RecipeInfo> byKey(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) {
            return Optional.empty();
        }
        return bridge.server()
                .getRecipeManager()
                .byKey(id)
                .filter(holder -> holder.value() instanceof CraftingRecipe)
                .map(this::info);
    }

    private RecipeInfo info(RecipeHolder<?> holder) {
        CraftingRecipe recipe = (CraftingRecipe) holder.value();
        String key = holder.id().toString();
        String category = recipe.category().name();
        ItemSnapshot result =
                bridge.itemCodec().snapshot(recipe.getResultItem(bridge.server().registryAccess()));
        if (!recipe.isSpecial() && recipe.getClass() == ShapedRecipe.class) {
            ShapedRecipe shaped = (ShapedRecipe) recipe;
            return new RecipeInfo.Shaped(
                    key,
                    recipe.getGroup(),
                    category,
                    result,
                    shaped.getWidth(),
                    shaped.getHeight(),
                    ingredients(recipe));
        }
        if (!recipe.isSpecial() && recipe.getClass() == ShapelessRecipe.class) {
            return new RecipeInfo.Shapeless(
                    key, recipe.getGroup(), category, result, ingredients(recipe));
        }
        return new RecipeInfo.Special(key, recipe.getGroup(), category, result);
    }

    private List<RecipeInfo.Ingredient> ingredients(CraftingRecipe recipe) {
        List<RecipeInfo.Ingredient> ingredients = new ArrayList<>();
        for (Ingredient ingredient : recipe.getIngredients()) {
            List<ItemSnapshot> choices = new ArrayList<>();
            for (ItemStack choice : ingredient.getItems()) {
                choices.add(bridge.itemCodec().snapshot(choice));
            }
            ingredients.add(new RecipeInfo.Ingredient(choices, !ingredient.isSimple()));
        }
        return ingredients;
    }
}
