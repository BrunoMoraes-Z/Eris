// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * An entity is about to be pushed. For a knockback of a living entity {@link #direct()} and {@link
 * #attacker()} are the same entity; for an explosion they are the exploding entity and the entity
 * of the damage source. Main thread; a handler must not retain the instance.
 */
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
    private final Optional<EntityBridge> direct;
    private final Optional<EntityBridge> attacker;
    private final Cause cause;
    private final double force;
    private Vec3d vector;
    private boolean cancelled;

    public Knockback(
            EntityBridge entity,
            Optional<EntityBridge> direct,
            Optional<EntityBridge> attacker,
            Cause cause,
            double force,
            Vec3d vector) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.direct = Objects.requireNonNull(direct, "direct");
        this.attacker = Objects.requireNonNull(attacker, "attacker");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.force = force;
        this.vector = Objects.requireNonNull(vector, "vector");
    }

    public EntityBridge entity() {
        return entity;
    }

    /** The entity that pushes. */
    public Optional<EntityBridge> direct() {
        return direct;
    }

    /** The entity responsible for the push. */
    public Optional<EntityBridge> attacker() {
        return attacker;
    }

    public Cause cause() {
        return cause;
    }

    public double force() {
        return force;
    }

    /**
     * The change of velocity. Bukkit's final knockback is the current velocity plus it, so the
     * binding converts both ways.
     */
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
