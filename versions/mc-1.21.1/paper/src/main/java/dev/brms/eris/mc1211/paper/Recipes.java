// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.ComplexRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.CraftingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.recipe.CookingBookCategory;
import org.bukkit.inventory.recipe.CraftingBookCategory;

/** Bukkit recipes built from the recipes the platform describes, for the events that show one. */
final class Recipes {

    private Recipes() {}

    /** The recipe of the block that cooks it; {@code source} stands in for unnamed ingredients. */
    static CookingRecipe<?> cooking(
            ErisServer server, RecipeInfo.Cooking info, ItemSnapshot source) {
        NamespacedKey key = key(info.key());
        ItemStack result = server.items().stack(info.result());
        RecipeChoice input =
                choice(
                        server,
                        info.input().choices().isEmpty()
                                ? new RecipeInfo.Ingredient(List.of(source), info.input().exact())
                                : info.input());
        float experience = info.experience();
        int ticks = info.ticks();
        CookingRecipe<?> recipe =
                switch (info.kind()) {
                    case FURNACE -> new FurnaceRecipe(key, result, input, experience, ticks);
                    case BLASTING -> new BlastingRecipe(key, result, input, experience, ticks);
                    case SMOKING -> new SmokingRecipe(key, result, input, experience, ticks);
                    case CAMPFIRE -> new CampfireRecipe(key, result, input, experience, ticks);
                };
        recipe.setGroup(info.group());
        recipe.setCategory(CookingBookCategory.valueOf(info.category()));
        return recipe;
    }

    /**
     * A crafting recipe. One the platform cannot describe, or one without a recipe in {@code info},
     * is a {@link ComplexRecipe} with its key and {@code result}.
     */
    static CraftingRecipe crafting(
            ErisServer server, String recipeKey, RecipeInfo info, ItemStack result) {
        if (info instanceof RecipeInfo.Shaped shaped
                && shaped.width() <= 3
                && shaped.height() <= 3) {
            return shaped(server, shaped);
        }
        if (info instanceof RecipeInfo.Shapeless shapeless && shapeless.ingredients().size() <= 9) {
            var recipe =
                    new ShapelessRecipe(
                            key(shapeless.key()), server.items().stack(shapeless.result()));
            for (RecipeInfo.Ingredient ingredient : shapeless.ingredients()) {
                if (!ingredient.choices().isEmpty()) {
                    recipe.addIngredient(choice(server, ingredient));
                }
            }
            recipe.setGroup(shapeless.group());
            recipe.setCategory(CraftingBookCategory.valueOf(shapeless.category()));
            return recipe;
        }
        var recipe = new Special(key(recipeKey), result);
        if (info instanceof RecipeInfo.Special special) {
            recipe.setGroup(special.group());
            recipe.setCategory(CraftingBookCategory.valueOf(special.category()));
        }
        return recipe;
    }

    private static ShapedRecipe shaped(ErisServer server, RecipeInfo.Shaped info) {
        var recipe = new ShapedRecipe(key(info.key()), server.items().stack(info.result()));
        String[] rows = new String[info.height()];
        for (int row = 0; row < info.height(); row++) {
            StringBuilder line = new StringBuilder(info.width());
            for (int column = 0; column < info.width(); column++) {
                int place = row * info.width() + column;
                line.append(
                        info.ingredients().get(place).choices().isEmpty()
                                ? ' '
                                : (char) ('a' + place));
            }
            rows[row] = line.toString();
        }
        recipe.shape(rows);
        for (int place = 0; place < info.ingredients().size(); place++) {
            RecipeInfo.Ingredient ingredient = info.ingredients().get(place);
            if (!ingredient.choices().isEmpty()) {
                recipe.setIngredient((char) ('a' + place), choice(server, ingredient));
            }
        }
        recipe.setGroup(info.group());
        recipe.setCategory(CraftingBookCategory.valueOf(info.category()));
        return recipe;
    }

    private static NamespacedKey key(String key) {
        return Objects.requireNonNull(NamespacedKey.fromString(key));
    }

    private static RecipeChoice choice(ErisServer server, RecipeInfo.Ingredient ingredient) {
        List<ItemSnapshot> choices = ingredient.choices();
        List<Material> materials = new ArrayList<>(choices.size());
        boolean exact = ingredient.exact();
        for (ItemSnapshot choice : choices) {
            Material material = server.items().materialOf(choice.typeKey());
            // A material choice takes vanilla item types only.
            exact |= !MaterialMapping.isVanilla(choice.typeKey()) || !material.isItem();
            materials.add(material);
        }
        if (!exact) {
            return new RecipeChoice.MaterialChoice(materials);
        }
        List<ItemStack> stacks = new ArrayList<>(choices.size());
        for (ItemSnapshot choice : choices) {
            stacks.add(server.items().stack(choice));
        }
        return new RecipeChoice.ExactChoice(stacks);
    }

    private static final class Special extends CraftingRecipe implements ComplexRecipe {
        private Special(NamespacedKey key, ItemStack result) {
            super(key, result);
        }
    }
}
