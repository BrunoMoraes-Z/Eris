// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** An entity is about to be pushed. Main thread; a handler must not retain the instance. */
public final class Knockback {

    /** Why. */
    public enum Cause {
        DAMAGE,
        ENTITY_ATTACK,
        EXPLOSION,
        SHIELD_BLOCK,
        SWEEP_ATTACK,
        PUSH,
        UNKNOWN
    }

    private final EntityBridge entity;
    private final Optional<EntityBridge> source;
    private final Cause cause;
    private final double force;
    private final Vec3d raw;
    private Vec3d vector;
    private boolean cancelled;

    public Knockback(
            EntityBridge entity,
            Optional<EntityBridge> source,
            Cause cause,
            double force,
            Vec3d raw,
            Vec3d vector) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.source = Objects.requireNonNull(source, "source");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.force = force;
        this.raw = Objects.requireNonNull(raw, "raw");
        this.vector = Objects.requireNonNull(vector, "vector");
    }

    public EntityBridge entity() {
        return entity;
    }

    public Optional<EntityBridge> source() {
        return source;
    }

    public Cause cause() {
        return cause;
    }

    public double force() {
        return force;
    }

    /** The knockback the game computed from the direction and the force. */
    public Vec3d raw() {
        return raw;
    }

    /** The change of velocity that is applied. */
    public Vec3d vector() {
        return vector;
    }

    public void vector(Vec3d vector) {
        this.vector = Objects.requireNonNull(vector, "vector");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
