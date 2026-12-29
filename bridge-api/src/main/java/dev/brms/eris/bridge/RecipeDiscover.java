// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to unlock a recipe. Main thread; a handler must not retain the instance. */
public final class RecipeDiscover {

    private final PlayerBridge player;
    private final String recipeKey;
    private boolean cancelled;

    public RecipeDiscover(PlayerBridge player, String recipeKey) {
        this.player = Objects.requireNonNull(player, "player");
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
    }

    public PlayerBridge player() {
        return player;
    }

    public String recipeKey() {
        return recipeKey;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
