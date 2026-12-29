// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A dispenser or dropper has nothing to dispense. Main thread; a handler must not retain the
 * instance.
 */
public final class FailedDispense {

    private final BlockRef block;
    private boolean effect;

    public FailedDispense(BlockRef block, boolean effect) {
        this.block = Objects.requireNonNull(block, "block");
        this.effect = effect;
    }

    public BlockRef block() {
        return block;
    }

    /** Whether the click sound plays. */
    public boolean effect() {
        return effect;
    }

    public void effect(boolean effect) {
        this.effect = effect;
    }
}
