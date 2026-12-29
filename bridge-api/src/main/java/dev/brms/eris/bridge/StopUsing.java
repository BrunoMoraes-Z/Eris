// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player stopped using an item. Main thread; a handler must not retain the instance. */
public record StopUsing(PlayerBridge player, ItemSnapshot item, int ticks) {

    public StopUsing {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(item, "item");
    }
}
