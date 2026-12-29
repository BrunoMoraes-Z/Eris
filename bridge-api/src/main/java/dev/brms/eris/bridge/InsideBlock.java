// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is inside a block that acts on it. Main thread; a handler must not retain the instance.
 */
public final class InsideBlock {

    private final EntityBridge entity;
    private final BlockRef block;
    private boolean cancelled;

    public InsideBlock(EntityBridge entity, BlockRef block) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.block = Objects.requireNonNull(block, "block");
    }

    public EntityBridge entity() {
        return entity;
    }

    public BlockRef block() {
        return block;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
