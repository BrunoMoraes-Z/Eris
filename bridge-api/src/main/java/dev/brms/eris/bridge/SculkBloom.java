// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** Sculk is about to receive charge. Main thread; a handler must not retain the instance. */
public final class SculkBloom {

    private final BlockRef block;
    private int charge;
    private boolean cancelled;

    public SculkBloom(BlockRef block, int charge) {
        this.block = Objects.requireNonNull(block, "block");
        this.charge = charge;
    }

    public BlockRef block() {
        return block;
    }

    public int charge() {
        return charge;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void charge(int charge) {
        if (charge != this.charge) {
            this.charge = Math.max(0, charge);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
