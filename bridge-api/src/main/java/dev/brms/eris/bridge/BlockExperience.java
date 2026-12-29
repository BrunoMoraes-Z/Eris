// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A block is about to drop experience, outside a block break. Main thread; a handler must not
 * retain the instance.
 */
public final class BlockExperience {

    private final BlockRef block;
    private int amount;

    public BlockExperience(BlockRef block, int amount) {
        this.block = Objects.requireNonNull(block, "block");
        this.amount = amount;
    }

    public BlockRef block() {
        return block;
    }

    public int amount() {
        return amount;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void amount(int amount) {
        if (amount != this.amount) {
            this.amount = Math.max(0, amount);
        }
    }
}
