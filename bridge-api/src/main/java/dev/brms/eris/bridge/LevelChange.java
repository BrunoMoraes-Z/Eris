// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player's level changed. Main thread; a handler must not retain the instance. */
public record LevelChange(PlayerBridge player, int oldLevel, int newLevel) {

    public LevelChange {
        Objects.requireNonNull(player, "player");
    }
}
