// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player clicked a recipe in the recipe book (ADR-069). Main thread; a handler must not retain
 * the instance.
 */
public final class RecipeBookClick {

    private final PlayerBridge player;
    private String recipeKey;
    private boolean makeAll;
    private boolean cancelled;

    public RecipeBookClick(PlayerBridge player, String recipeKey, boolean makeAll) {
        this.player = Objects.requireNonNull(player, "player");
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
        this.makeAll = makeAll;
    }

    public PlayerBridge player() {
        return player;
    }

    public String recipeKey() {
        return recipeKey;
    }

    public void recipeKey(String recipeKey) {
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
    }

    public boolean makeAll() {
        return makeAll;
    }

    public void makeAll(boolean makeAll) {
        this.makeAll = makeAll;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
