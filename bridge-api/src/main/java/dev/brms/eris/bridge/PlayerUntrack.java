// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is no longer shown to a player. Main thread; a handler must not retain the instance.
 */
public record PlayerUntrack(PlayerBridge player, EntityBridge entity) {

    public PlayerUntrack {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(entity, "entity");
    }
}
