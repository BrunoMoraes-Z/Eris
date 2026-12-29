// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * An entity has waited in a portal and is about to travel. Main thread; a handler must not retain
 * the instance.
 */
public final class PortalReady {

    private final EntityBridge entity;
    private Optional<WorldBridge> target;
    private final PortalEnter.Type type;
    private boolean cancelled;

    public PortalReady(EntityBridge entity, Optional<WorldBridge> target, PortalEnter.Type type) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.target = Objects.requireNonNull(target, "target");
        this.type = Objects.requireNonNull(type, "type");
    }

    public EntityBridge entity() {
        return entity;
    }

    public Optional<WorldBridge> target() {
        return target;
    }

    public void target(Optional<WorldBridge> target) {
        this.target = Objects.requireNonNull(target, "target");
    }

    public PortalEnter.Type type() {
        return type;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
