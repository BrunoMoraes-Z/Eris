// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player stopped mining a block. Main thread; a handler must not retain the instance. */
public record BlockDamageAbort(PlayerBridge player, BlockRef block, LiveStack item) {

    public BlockDamageAbort {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(item, "item");
    }
}
