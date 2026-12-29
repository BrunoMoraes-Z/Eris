// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player changed the settings of a recipe book. Main thread; a handler must not retain the
 * instance.
 */
public record RecipeBookSettings(PlayerBridge player, Book book, boolean open, boolean filtering) {

    /** The recipe book. */
    public enum Book {
        CRAFTING,
        FURNACE,
        BLAST_FURNACE,
        SMOKER
    }

    public RecipeBookSettings {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(book, "book");
    }
}
