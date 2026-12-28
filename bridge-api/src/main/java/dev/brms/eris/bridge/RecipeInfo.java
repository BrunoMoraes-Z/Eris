// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/** A recipe as plain values (ADR-069 section 2). */
@AnyThread
public sealed interface RecipeInfo {

    String key();

    String group();

    ItemSnapshot result();

    record Shaped(
            String key,
            String group,
            String category,
            ItemSnapshot result,
            int width,
            int height,
            List<Ingredient> ingredients)
            implements RecipeInfo {
        public Shaped {
            ingredients = List.copyOf(ingredients);
        }
    }

    record Shapeless(
            String key,
            String group,
            String category,
            ItemSnapshot result,
            List<Ingredient> ingredients)
            implements RecipeInfo {
        public Shapeless {
            ingredients = List.copyOf(ingredients);
        }
    }

    record Cooking(
            String key,
            String group,
            String category,
            ItemSnapshot result,
            CookingKind kind,
            Ingredient input,
            float experience,
            int ticks)
            implements RecipeInfo {}

    record Stonecutting(String key, String group, ItemSnapshot result, Ingredient input)
            implements RecipeInfo {}

    record Smithing(
            String key,
            ItemSnapshot result,
            Ingredient template,
            Ingredient base,
            Ingredient addition,
            boolean trim)
            implements RecipeInfo {
        /** A smithing recipe has no group. */
        @Override
        public String group() {
            return "";
        }
    }

    /** A crafting recipe whose code decides; the result may be empty. Bukkit: ComplexRecipe. */
    record Special(String key, String group, String category, ItemSnapshot result)
            implements RecipeInfo {}

    /** No choices: an empty place. Exact: the components count, not only the item. */
    record Ingredient(List<ItemSnapshot> choices, boolean exact) {
        public Ingredient {
            choices = List.copyOf(choices);
        }
    }
}
