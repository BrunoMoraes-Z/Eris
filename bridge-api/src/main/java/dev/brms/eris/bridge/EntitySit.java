// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to sit down or stand up. Main thread; a handler must not retain the instance.
 */
public final class EntitySit {

    private final EntityBridge entity;
    private final boolean sitting;
    private boolean cancelled;

    public EntitySit(EntityBridge entity, boolean sitting) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.sitting = sitting;
    }

    public EntityBridge entity() {
        return entity;
    }

    public boolean sitting() {
        return sitting;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
