// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A living entity moved. Main thread; a handler must not retain the instance. */
public final class EntityMove {

    private final LivingEntityBridge entity;
    private LocationRecord from;
    private LocationRecord to;
    private boolean cancelled;

    public EntityMove(LivingEntityBridge entity, LocationRecord from, LocationRecord to) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public LocationRecord from() {
        return from;
    }

    public void from(LocationRecord from) {
        this.from = Objects.requireNonNull(from, "from");
    }

    public LocationRecord to() {
        return to;
    }

    public void to(LocationRecord to) {
        this.to = Objects.requireNonNull(to, "to");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
