// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player's item broke. Main thread; a handler must not retain the instance. */
public record ItemBreak(PlayerBridge player, ItemSnapshot item) {

    public ItemBreak {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(item, "item");
    }
}
