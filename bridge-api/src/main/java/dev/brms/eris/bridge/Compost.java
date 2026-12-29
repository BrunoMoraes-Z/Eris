// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A composter is about to take an item. Main thread; a handler must not retain the instance. */
public final class Compost {

    private final BlockRef block;
    private final ItemSnapshot item;
    private final Optional<EntityBridge> entity;
    private boolean raises;
    private final boolean cancellable;
    private boolean cancelled;

    public Compost(
            BlockRef block, ItemSnapshot item, Optional<EntityBridge> entity, boolean raises) {
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.raises = raises;
        this.cancellable = entity.isPresent();
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot item() {
        return item;
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    /** Whether the level rises. */
    public boolean raises() {
        return raises;
    }

    public void raises(boolean raises) {
        this.raises = raises;
    }

    /** Whether an entity adds the item; a hopper's cannot be refused. */
    public boolean cancellable() {
        return cancellable;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Changes nothing when the event is not {@link #cancellable()}. */
    public void cancelled(boolean cancelled) {
        if (cancellable) {
            this.cancelled = cancelled;
        }
    }
}
