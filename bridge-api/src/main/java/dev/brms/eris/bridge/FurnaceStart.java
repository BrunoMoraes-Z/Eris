// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A furnace is about to start cooking an item (ADR-070). Not cancellable. */
public final class FurnaceStart {

    private final BlockRef block;
    private final LiveStack source;
    private final RecipeInfo.Cooking recipe;
    private int totalTicks;

    public FurnaceStart(
            BlockRef block, LiveStack source, RecipeInfo.Cooking recipe, int totalTicks) {
        this.block = Objects.requireNonNull(block, "block");
        this.source = Objects.requireNonNull(source, "source");
        this.recipe = Objects.requireNonNull(recipe, "recipe");
        this.totalTicks = totalTicks;
    }

    public BlockRef block() {
        return block;
    }

    public LiveStack source() {
        return source;
    }

    /** For this event only; a mod's cooking recipe is described too. */
    public RecipeInfo.Cooking recipe() {
        return recipe;
    }

    /** The cooking time, at least 1: the game tests for equality. */
    public int totalTicks() {
        return totalTicks;
    }

    /** Setting the current value changes nothing; any other is kept in range. */
    public void totalTicks(int totalTicks) {
        if (totalTicks != this.totalTicks) {
            this.totalTicks = Math.max(1, totalTicks);
        }
    }
}
