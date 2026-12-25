// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A criterion of the game (ADR-058).
 *
 * @param name the game's name, for example {@code dummy} or {@code minecraft.mined:minecraft.stone}
 * @param readOnly whether only the game may write its scores, as for {@code health}
 * @param defaultRender how the player list shows its scores unless told otherwise
 */
public record ScoreCriterion(String name, boolean readOnly, Render defaultRender) {

    /** The names are those of the game and of Bukkit's {@code RenderType}. */
    public enum Render {
        INTEGER,
        HEARTS
    }

    public ScoreCriterion {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(defaultRender, "defaultRender");
    }
}
