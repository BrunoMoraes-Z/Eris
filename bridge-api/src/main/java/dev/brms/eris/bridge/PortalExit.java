// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An entity is about to leave a portal. Main thread; a handler must not retain the instance. */
public final class PortalExit {

    private final EntityBridge entity;
    private final LocationRecord from;
    private LocationRecord to;
    private final Vec3d velocityBefore;
    private Vec3d velocityAfter;
    private boolean cancelled;

    public PortalExit(
            EntityBridge entity,
            LocationRecord from,
            LocationRecord to,
            Vec3d velocityBefore,
            Vec3d velocityAfter) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.velocityBefore = Objects.requireNonNull(velocityBefore, "velocityBefore");
        this.velocityAfter = Objects.requireNonNull(velocityAfter, "velocityAfter");
    }

    public EntityBridge entity() {
        return entity;
    }

    public LocationRecord from() {
        return from;
    }

    public LocationRecord to() {
        return to;
    }

    public void to(LocationRecord to) {
        this.to = Objects.requireNonNull(to, "to");
    }

    public Vec3d velocityBefore() {
        return velocityBefore;
    }

    public Vec3d velocityAfter() {
        return velocityAfter;
    }

    public void velocityAfter(Vec3d velocityAfter) {
        this.velocityAfter = Objects.requireNonNull(velocityAfter, "velocityAfter");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
