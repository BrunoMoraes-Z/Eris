// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A furnace is about to finish cooking an item (ADR-070). */
public final class FurnaceSmelt {

    private final BlockRef block;
    private final LiveStack source;
    private final RecipeInfo.Cooking recipe;
    private ItemSnapshot result;
    private boolean cancelled;

    public FurnaceSmelt(
            BlockRef block, LiveStack source, RecipeInfo.Cooking recipe, ItemSnapshot result) {
        this.block = Objects.requireNonNull(block, "block");
        this.source = Objects.requireNonNull(source, "source");
        this.recipe = Objects.requireNonNull(recipe, "recipe");
        this.result = Objects.requireNonNull(result, "result");
    }

    public BlockRef block() {
        return block;
    }

    public LiveStack source() {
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
