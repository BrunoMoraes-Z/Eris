// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * Whose score is written (ADR-058). The entity matters for one thing: when the objective updates
 * display names, the score shows the entity's name; an entry without one leaves the display alone.
 *
 * @param entry the key of the score: a player's name, another entity's UUID, or any text
 * @param entity the live entity, or empty when the caller only has the text
 */
public record ScoreOwner(String entry, Optional<EntityBridge> entity) {

    public ScoreOwner {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(entity, "entity");
    }

    /** An owner known by its text only. */
    public static ScoreOwner named(String entry) {
        return new ScoreOwner(entry, Optional.empty());
    }
}
