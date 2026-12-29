// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A brewing stand or campfire is about to start on an item. Main thread; a handler must not retain
 * the instance.
 */
public final class CookStart {

    /** The block. */
    public enum Kind {
        BREWING,
        CAMPFIRE
    }

    private final BlockRef block;
    private final Kind kind;
    private final ItemSnapshot item;
    private final Optional<RecipeInfo.Cooking> recipe;
    private int total;
    private int recipeTotal;

    public CookStart(
            BlockRef block,
            Kind kind,
            ItemSnapshot item,
            Optional<RecipeInfo.Cooking> recipe,
            int total,
            int recipeTotal) {
        this.block = Objects.requireNonNull(block, "block");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.item = Objects.requireNonNull(item, "item");
        this.recipe = Objects.requireNonNull(recipe, "recipe");
        this.total = total;
        this.recipeTotal = recipeTotal;
    }

    public BlockRef block() {
        return block;
    }

    public Kind kind() {
        return kind;
    }

    public ItemSnapshot item() {
        return item;
    }

    /** The campfire recipe; empty for a brewing stand. */
    public Optional<RecipeInfo.Cooking> recipe() {
        return recipe;
    }

    /** The ticks this item takes. */
    public int total() {
        return total;
    }

    /** Setting the current value changes nothing. Kept at 1 or more. */
    public void total(int total) {
        if (total != this.total) {
            this.total = Math.max(1, total);
        }
    }

    /** Brewing: the ticks of a whole brew, which the client scales by. Campfire: not read. */
    public int recipeTotal() {
        return recipeTotal;
    }

    /** Setting the current value changes nothing. Kept at 1 or more. */
    public void recipeTotal(int recipeTotal) {
        if (recipeTotal != this.recipeTotal) {
            this.recipeTotal = Math.max(1, recipeTotal);
        }
    }
}
