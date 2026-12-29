// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The air of an entity is about to change. Main thread; a handler must not retain the instance. */
public final class AirChange {

    private final EntityBridge entity;
    private int amount;
    private boolean cancelled;

    public AirChange(EntityBridge entity, int amount) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.amount = amount;
    }

    public EntityBridge entity() {
        return entity;
    }

    public int amount() {
        return amount;
    }

    public void amount(int amount) {
        this.amount = amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
