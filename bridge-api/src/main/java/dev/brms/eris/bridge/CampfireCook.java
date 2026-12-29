// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A campfire is about to finish an item. Main thread; a handler must not retain the instance. */
public final class CampfireCook {

    private final BlockRef block;
    private final ItemSnapshot source;
    private final RecipeInfo.Cooking recipe;
    private ItemSnapshot result;
    private boolean cancelled;

    public CampfireCook(
            BlockRef block, ItemSnapshot source, RecipeInfo.Cooking recipe, ItemSnapshot result) {
        this.block = Objects.requireNonNull(block, "block");
        this.source = Objects.requireNonNull(source, "source");
        this.recipe = Objects.requireNonNull(recipe, "recipe");
        this.result = Objects.requireNonNull(result, "result");
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot source() {
        return source;
    }

    public RecipeInfo.Cooking recipe() {
        return recipe;
    }

    public ItemSnapshot result() {
        return result;
    }

    public void result(ItemSnapshot result) {
        this.result = Objects.requireNonNull(result, "result");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
