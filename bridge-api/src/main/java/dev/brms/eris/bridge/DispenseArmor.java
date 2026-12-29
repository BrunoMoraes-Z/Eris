// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A dispenser is about to dress an entity. Main thread; a handler must not retain the instance. */
public final class DispenseArmor {

    private final BlockRef block;
    private ItemSnapshot item;
    private final LivingEntityBridge target;
    private boolean cancelled;

    public DispenseArmor(BlockRef block, ItemSnapshot item, LivingEntityBridge target) {
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
        this.target = Objects.requireNonNull(target, "target");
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

    public LivingEntityBridge target() {
        return target;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
