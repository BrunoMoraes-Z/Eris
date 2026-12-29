// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The redstone current of a block changes. Main thread; a handler must not retain the instance. */
public final class BlockRedstone {

    private final BlockRef block;
    private final int oldCurrent;
    private int newCurrent;

    public BlockRedstone(BlockRef block, int oldCurrent, int newCurrent) {
        this.block = Objects.requireNonNull(block, "block");
        this.oldCurrent = oldCurrent;
        this.newCurrent = newCurrent;
    }

    public BlockRef block() {
        return block;
    }

    public int oldCurrent() {
        return oldCurrent;
    }

    public int newCurrent() {
        return newCurrent;
    }

    /** Setting the current value changes nothing. Kept within 0 and 15. */
    public void newCurrent(int newCurrent) {
        if (newCurrent != this.newCurrent) {
            this.newCurrent = Math.min(15, Math.max(0, newCurrent));
        }
    }
}
