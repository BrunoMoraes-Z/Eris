// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player's item broke. Main thread; a handler must not retain the instance.
 *
 * @param item a copy on purpose (ADR-071 "Mob data"): the game takes one off the stack right after
 *     the hook
 */
public record ItemBreak(PlayerBridge player, ItemSnapshot item) {

    public ItemBreak {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(item, "item");
    }
}
