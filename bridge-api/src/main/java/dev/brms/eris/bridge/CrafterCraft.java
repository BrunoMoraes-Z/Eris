// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A crafter is about to craft. Main thread; a handler must not retain the instance. */
public final class CrafterCraft {

    private final BlockRef block;
    private final String recipeKey;
    private ItemSnapshot result;
    private boolean cancelled;

    public CrafterCraft(BlockRef block, String recipeKey, ItemSnapshot result) {
        this.block = Objects.requireNonNull(block, "block");
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
        this.result = Objects.requireNonNull(result, "result");
    }

    public BlockRef block() {
        return block;
    }

    public String recipeKey() {
        return recipeKey;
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
