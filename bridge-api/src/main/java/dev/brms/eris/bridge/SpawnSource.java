// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * Why an entity is spawning (ADR-071).
 *
 * @param reason the game's name of the spawn type, in lower case, such as {@code natural}, {@code
 *     spawner} or {@code trial_spawner}; the binding maps a name it does not know to {@code
 *     DEFAULT}
 * @param spawner the block of the mob spawner or trial spawner
 */
public record SpawnSource(String reason, Optional<BlockRef> spawner) {

    public SpawnSource {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(spawner, "spawner");
    }
}
