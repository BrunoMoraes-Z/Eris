// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A dispenser or dropper is about to choose its item. Main thread; a handler must not retain the
 * instance.
 */
public final class PreDispense {

    private final BlockRef block;
    private final ItemSnapshot item;
    private final int slot;
    private boolean cancelled;

    public PreDispense(BlockRef block, ItemSnapshot item, int slot) {
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
        this.slot = slot;
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot item() {
        return item;
    }

    public int slot() {
        return slot;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
