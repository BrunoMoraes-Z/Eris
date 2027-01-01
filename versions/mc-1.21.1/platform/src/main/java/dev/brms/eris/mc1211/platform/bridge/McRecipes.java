// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CookingKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeDirectory;
import dev.brms.eris.bridge.RecipeInfo;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;

/**
 * The recipes Bukkit can show (ADR-069 section 2). Only the game's own recipe classes get a typed
 * record, compared by class: a mod's subclass may copy the contents of its inputs or damage a tool,
 * and a plugin that pays a result out without running the recipe must not mistake it for a plain
 * one. A mod's crafting recipe is {@code Special}; recipes of other mod types are left out.
 *
 * <p>The list is built on first use and kept while the recipe manager answers the same collection,
 * which a data pack reload and {@code replaceRecipes} change. Server thread state.
 */
final class McRecipes implements RecipeDirectory {

    private final ErisGameBridge bridge;

    private Collection<RecipeHolder<?>> source;
    private List<RecipeInfo> all;
    private Map<String, RecipeInfo> byKey;
    private boolean failureLogged;

    McRecipes(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public List<RecipeInfo> all() {
        bridge.requireMainThread("recipe list");
        refresh();
        if (all == null) {
            Map<String, RecipeInfo> found = new LinkedHashMap<>();
            for (RecipeHolder<?> holder : source) {
                RecipeInfo info = convert(holder);
                if (info != null) {
                    found.put(info.key(), info);
                }
            }
            byKey = found;
            all = List.copyOf(found.values());
        }
        return all;
    }

    @Override
    public Optional<RecipeInfo> byKey(String key) {
        bridge.requireMainThread("recipe lookup");
        refresh();
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) {
            return Optional.empty();
        }
        if (byKey != null) {
            return Optional.ofNullable(byKey.get(id.toString()));
        }
        return bridge.server().getRecipeManager().byKey(id).map(this::convert);
    }

    private void refresh() {
        Collection<RecipeHolder<?>> now = bridge.server().getRecipeManager().getOrderedRecipes();
        if (now != source) {
            source = now;
            all = null;
            byKey = null;
            failureLogged = false;
        }
    }

    /** Null for a recipe Bukkit has no type for, or whose code threw. */
    @Nullable
    private RecipeInfo convert(RecipeHolder<?> holder) {
        try {
            return info(holder.id().toString(), holder.value());
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                bridge.logFailure(
                        "recipe listing: " + holder.id() + " and possibly others are left out", t);
            }
            return null;
        }
    }

    @Nullable
    private RecipeInfo info(String key, Recipe<?> recipe) {
        HolderLookup.Provider registries = bridge.server().registryAccess();
        Class<?> type = recipe.getClass();
        if (type == ShapedRecipe.class) {
            ShapedRecipe shaped = (ShapedRecipe) recipe;
            List<RecipeInfo.Ingredient> ingredients = ingredients(shaped.getIngredients());
            if (ingredients != null) {
                return new RecipeInfo.Shaped(
                        key,
                        shaped.getGroup(),
                        shaped.category().name(),
                        result(recipe, registries),
                        shaped.getWidth(),
                        shaped.getHeight(),
                        ingredients);
            }
        } else if (type == ShapelessRecipe.class) {
            ShapelessRecipe shapeless = (ShapelessRecipe) recipe;
            List<RecipeInfo.Ingredient> ingredients = ingredients(shapeless.getIngredients());
            if (ingredients != null) {
                return new RecipeInfo.Shapeless(
                        key,
                        shapeless.getGroup(),
                        shapeless.category().name(),
                        result(recipe, registries),
                        ingredients);
            }
        } else if (type == SmeltingRecipe.class
                || type == BlastingRecipe.class
                || type == SmokingRecipe.class
                || type == CampfireCookingRecipe.class) {
            AbstractCookingRecipe cooking = (AbstractCookingRecipe) recipe;
            RecipeInfo.Ingredient input = ingredient(cooking.getIngredients().get(0));
            return input == null
                    ? null
                    : new RecipeInfo.Cooking(
                            key,
                            cooking.getGroup(),
                            cooking.category().name(),
                            result(recipe, registries),
                            kind(cooking.getType()),
                            input,
                            cooking.getExperience(),
                            cooking.getCookingTime());
        } else if (type == StonecutterRecipe.class) {
            StonecutterRecipe cut = (StonecutterRecipe) recipe;
            RecipeInfo.Ingredient input = ingredient(cut.getIngredients().get(0));
            return input == null
                    ? null
                    : new RecipeInfo.Stonecutting(
                            key, cut.getGroup(), result(recipe, registries), input);
        } else if (type == SmithingTransformRecipe.class) {
            SmithingTransformRecipe smithing = (SmithingTransformRecipe) recipe;
            return smithing(
                    key,
                    result(recipe, registries),
                    smithing.template,
                    smithing.base,
                    smithing.addition,
                    false);
        } else if (type == SmithingTrimRecipe.class) {
            SmithingTrimRecipe trim = (SmithingTrimRecipe) recipe;
            // As Paper: a trim has no result of its own, the game's is a random sample.
            return smithing(
                    key,
                    ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0),
                    trim.template,
                    trim.base,
                    trim.addition,
                    true);
        }
        if (recipe.getType() == RecipeType.CRAFTING && recipe instanceof CraftingRecipe crafting) {
            return new RecipeInfo.Special(
                    key,
                    crafting.getGroup(),
                    crafting.category().name(),
                    result(recipe, registries));
        }
        return null;
    }

    @Nullable
    private RecipeInfo smithing(
            String key,
            ItemSnapshot result,
            Ingredient template,
            Ingredient base,
            Ingredient addition,
            boolean trim) {
        RecipeInfo.Ingredient first = ingredient(template);
        RecipeInfo.Ingredient second = ingredient(base);
        RecipeInfo.Ingredient third = ingredient(addition);
        return first == null || second == null || third == null
                ? null
                : new RecipeInfo.Smithing(key, result, first, second, third, trim);
    }

    private ItemSnapshot result(Recipe<?> recipe, HolderLookup.Provider registries) {
        ItemStack stack = recipe.getResultItem(registries);
        return bridge.itemCodec().snapshot(stack);
    }

    /** Null when one of them cannot be described; a crafting recipe is then {@code Special}. */
    @Nullable
    private List<RecipeInfo.Ingredient> ingredients(List<Ingredient> ingredients) {
        List<RecipeInfo.Ingredient> described = new ArrayList<>(ingredients.size());
        for (Ingredient each : ingredients) {
            RecipeInfo.Ingredient one = ingredient(each);
            if (one == null) {
                return null;
            }
            described.add(one);
        }
        return described;
    }

    /**
     * A simple ingredient is its items; any other (components, a mod's own test) keeps the full
     * stacks and is exact. One that is not an empty place and lists no item, an empty tag included,
     * cannot be described: NeoForge lists a named barrier for such a tag.
     */
    @Nullable
    private RecipeInfo.Ingredient ingredient(Ingredient ingredient) {
        boolean exact = !ingredient.isSimple();
        if (!ingredient.isEmpty() && ingredient.hasNoItems()) {
            return null;
        }
        ItemStack[] items = ingredient.getItems();
        List<ItemSnapshot> choices = new ArrayList<>(items.length);
        for (ItemStack item : items) {
            choices.add(bridge.itemCodec().snapshot(item));
        }
        return new RecipeInfo.Ingredient(choices, exact);
    }

    private static CookingKind kind(RecipeType<?> type) {
        if (type == RecipeType.BLASTING) {
            return CookingKind.BLASTING;
        }
        if (type == RecipeType.SMOKING) {
            return CookingKind.SMOKING;
        }
        return type == RecipeType.CAMPFIRE_COOKING ? CookingKind.CAMPFIRE : CookingKind.FURNACE;
    }
}
