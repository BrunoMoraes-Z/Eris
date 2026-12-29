// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A mob is about to look for a path. Main thread; a handler must not retain the instance. */
public final class EntityPathfind {

    private final EntityBridge entity;
    private final Optional<EntityBridge> target;
    private final LocationRecord place;
    private boolean cancelled;

    public EntityPathfind(
            EntityBridge entity, Optional<EntityBridge> target, LocationRecord place) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.target = Objects.requireNonNull(target, "target");
        this.place = Objects.requireNonNull(place, "place");
    }

    public EntityBridge entity() {
        return entity;
    }

    public Optional<EntityBridge> target() {
        return target;
    }

    public LocationRecord place() {
        return place;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
