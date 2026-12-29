// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A slime is about to wander, swim, turn or go after a target. Main thread; a handler must not
 * retain the instance.
 */
public final class SlimeAction {

    /** What it does; only {@code TURN} reads the yaw and only {@code TARGET} has a target. */
    public enum Kind {
        WANDER,
        SWIM,
        TURN,
        TARGET
    }

    private final EntityBridge slime;
    private final Kind kind;
    private float yaw;
    private final Optional<LivingEntityBridge> target;
    private boolean cancelled;

    public SlimeAction(
            EntityBridge slime, Kind kind, float yaw, Optional<LivingEntityBridge> target) {
        this.slime = Objects.requireNonNull(slime, "slime");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.yaw = yaw;
        this.target = Objects.requireNonNull(target, "target");
    }

    public EntityBridge slime() {
        return slime;
    }

    public Kind kind() {
        return kind;
    }

    public float yaw() {
        return yaw;
    }

    public void yaw(float yaw) {
        this.yaw = yaw;
    }

    public Optional<LivingEntityBridge> target() {
        return target;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
