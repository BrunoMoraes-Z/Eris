// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** The anger of a mob is about to change. Main thread; a handler must not retain the instance. */
public final class MobAnger {

    /** The mob. */
    public enum Kind {
        ZOMBIFIED_PIGLIN,
        WARDEN
    }

    private final LivingEntityBridge entity;
    private final Kind kind;
    private final Optional<EntityBridge> target;
    private final int oldAnger;
    private int newAnger;
    private boolean cancelled;

    public MobAnger(
            LivingEntityBridge entity,
            Kind kind,
            Optional<EntityBridge> target,
            int oldAnger,
            int newAnger) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.target = Objects.requireNonNull(target, "target");
        this.oldAnger = oldAnger;
        this.newAnger = newAnger;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public Kind kind() {
        return kind;
    }

    public Optional<EntityBridge> target() {
        return target;
    }

    public int oldAnger() {
        return oldAnger;
    }

    public int newAnger() {
        return newAnger;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void newAnger(int newAnger) {
        if (newAnger != this.newAnger) {
            this.newAnger = Math.max(0, newAnger);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
