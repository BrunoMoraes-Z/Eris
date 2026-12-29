// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to drop an item it was not killed for. Main thread; a handler must not retain
 * the instance.
 */
public final class EntityDropItem {

    private final EntityBridge entity;
    private final EntityBridge item;
    private boolean cancelled;

    public EntityDropItem(EntityBridge entity, EntityBridge item) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.item = Objects.requireNonNull(item, "item");
    }

    public EntityBridge entity() {
        return entity;
    }

    /** The item entity. */
    public EntityBridge item() {
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
