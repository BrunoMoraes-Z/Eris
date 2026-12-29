// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A vault is about to show an item. Main thread; a handler must not retain the instance. */
public final class VaultDisplay {

    private final BlockRef block;
    private ItemSnapshot item;
    private boolean cancelled;

    public VaultDisplay(BlockRef block, ItemSnapshot item) {
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot item() {
        return item;
    }

    public void item(ItemSnapshot item) {
        this.item = Objects.requireNonNull(item, "item");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
