// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.ComplexRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.CraftingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.SmithingTrimRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.recipe.CookingBookCategory;
import org.bukkit.inventory.recipe.CraftingBookCategory;

/**
 * The Bukkit objects of the neutral recipes (ADR-069 section 2), made as Paper's {@code
 * toBukkitRecipe} makes them. A new object on each call, as there.
 */
final class BukkitRecipes {

    private static final Set<String> FAILURES = ConcurrentHashMap.newKeySet();

    private BukkitRecipes() {}

    /**
     * Null for a recipe the API refuses to build (its constructors check what they are given), so
     * that one odd recipe breaks neither the listing nor the click of a player.
     */
    static Recipe recipe(ErisServer server, RecipeInfo info) {
        try {
            return build(server, info);
        } catch (RuntimeException e) {
            if (FAILURES.add(info.key())) {
                server.getLogger()
                        .warning("The recipe " + info.key() + " cannot be shown to plugins: " + e);
            }
            return null;
        }
    }

    /**
     * The recipe a machine is about to craft with (ADR-071 I7), never null: one the platform does
     * not describe, or the API refuses, is a {@link ComplexRecipe} with its key and {@code result},
     * and so is a special one, which shows what it makes this time.
     */
    static CraftingRecipe crafting(
            ErisServer server, String recipeKey, RecipeInfo info, ItemStack result) {
        if ((info instanceof RecipeInfo.Shaped || info instanceof RecipeInfo.Shapeless)
                && recipe(server, info) instanceof CraftingRecipe built) {
            return built;
        }
        Complex made = new Complex(key(recipeKey), result);
        if (info instanceof RecipeInfo.Special special) {
            made.setGroup(special.group());
            made.setCategory(CraftingBookCategory.valueOf(special.category()));
        }
        return made;
    }

    /**
     * The server's recipe of that key, or null. Public for the inventories of the facade. A key the
     * API refuses reads as none, for the same reason as in {@link #recipe}.
     */
    public static Recipe matching(String key) {
        try {
            NamespacedKey parsed = NamespacedKey.fromString(key);
            return parsed == null ? null : Bukkit.getRecipe(parsed);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Recipe build(ErisServer server, RecipeInfo info) {
        NamespacedKey key = key(info.key());
        return switch (info) {
            case RecipeInfo.Shaped shaped -> shaped(server, key, shaped);
            case RecipeInfo.Shapeless shapeless -> {
                ShapelessRecipe made = new ShapelessRecipe(key, stack(server, shapeless.result()));
                made.setGroup(shapeless.group());
                made.setCategory(CraftingBookCategory.valueOf(shapeless.category()));
                for (RecipeInfo.Ingredient ingredient : shapeless.ingredients()) {
                    made.addIngredient(choice(server, ingredient, null));
                }
                yield made;
            }
            case RecipeInfo.Cooking cooking -> cooking(server, cooking, null);
            case RecipeInfo.Stonecutting cut -> {
                StonecuttingRecipe made =
                        new StonecuttingRecipe(
                                key,
                                stack(server, cut.result()),
                                choice(server, cut.input(), null));
                made.setGroup(cut.group());
                yield made;
            }
            case RecipeInfo.Smithing smithing ->
                    smithing.trim()
                            ? new SmithingTrimRecipe(
                                    key,
                                    choice(server, smithing.template(), null),
                                    choice(server, smithing.base(), null),
                                    choice(server, smithing.addition(), null))
                            : new SmithingTransformRecipe(
                                    key,
                                    stack(server, smithing.result()),
                                    choice(server, smithing.template(), null),
                                    choice(server, smithing.base(), null),
                                    choice(server, smithing.addition(), null));
            case RecipeInfo.Special special -> {
                Complex made = new Complex(key, stack(server, special.result()));
                made.setGroup(special.group());
                made.setCategory(CraftingBookCategory.valueOf(special.category()));
                yield made;
            }
        };
    }

    /** {@code source} stands in for an ingredient a furnace's recipe does not name. */
    static CookingRecipe<?> cooking(
            ErisServer server, RecipeInfo.Cooking info, ItemSnapshot source) {
        NamespacedKey key = key(info.key());
        ItemStack result = stack(server, info.result());
        RecipeChoice input = choice(server, info.input(), source);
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

    /** The rows are lettered in order, as Paper does; an empty place keeps its letter unset. */
    private static ShapedRecipe shaped(
            ErisServer server, NamespacedKey key, RecipeInfo.Shaped info) {
        ShapedRecipe recipe = new ShapedRecipe(key, stack(server, info.result()));
        recipe.setGroup(info.group());
        recipe.setCategory(CraftingBookCategory.valueOf(info.category()));
        String[] rows = new String[info.height()];
        for (int row = 0; row < rows.length; row++) {
            StringBuilder letters = new StringBuilder(info.width());
            for (int column = 0; column < info.width(); column++) {
                letters.append((char) ('a' + row * info.width() + column));
            }
            rows[row] = letters.toString();
        }
        recipe.shape(rows);
        for (int place = 0; place < info.ingredients().size(); place++) {
            RecipeInfo.Ingredient ingredient = info.ingredients().get(place);
            if (!ingredient.choices().isEmpty()) {
                recipe.setIngredient((char) ('a' + place), choice(server, ingredient, null));
            }
        }
        return recipe;
    }

    private static RecipeChoice choice(
            ErisServer server, RecipeInfo.Ingredient ingredient, ItemSnapshot source) {
        List<ItemSnapshot> choices = ingredient.choices();
        if (choices.isEmpty()) {
            if (source == null) {
                return RecipeChoice.empty();
            }
            choices = List.of(source);
        }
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

    /** Air for an empty result, which a recipe may have and a stack of the bridge is not. */
    private static ItemStack stack(ErisServer server, ItemSnapshot snapshot) {
        return snapshot.isEmpty() ? new ItemStack(Material.AIR) : server.items().stack(snapshot);
    }

    private static NamespacedKey key(String key) {
        return Objects.requireNonNull(NamespacedKey.fromString(key), key);
    }

    /** A crafting recipe whose code decides. */
    private static final class Complex extends CraftingRecipe implements ComplexRecipe {
        Complex(NamespacedKey key, ItemStack result) {
            super(key, result);
        }
    }
}
