// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/** The recipes Bukkit can show (ADR-069 section 2). */
public interface RecipeDirectory {

    /** Every recipe Bukkit can show, in the game's order. Same list until the recipes change. */
    @MainThread
    List<RecipeInfo> all();

    /** One recipe by key, converting only that one (ADR-070). */
    @MainThread
    Optional<RecipeInfo> byKey(String key);

    /** A directory without any recipe. */
    @AnyThread
    static RecipeDirectory none() {
        return new RecipeDirectory() {
            @Override
            public List<RecipeInfo> all() {
                return List.of();
            }

            @Override
            public Optional<RecipeInfo> byKey(String key) {
                return Optional.empty();
            }
        };
    }
}
