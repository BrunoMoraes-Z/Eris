// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A state of a mob is about to flip. Main thread; a handler must not retain the instance. */
public final class MobFlag {

    /** The state: a bat that is awake, a strider that shivers. */
    public enum Kind {
        BAT_AWAKE,
        STRIDER_COLD
    }

    private final EntityBridge entity;
    private final Kind kind;
    private final boolean on;
    private boolean cancelled;

    public MobFlag(EntityBridge entity, Kind kind, boolean on) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.on = on;
    }

    public EntityBridge entity() {
        return entity;
    }

    public Kind kind() {
        return kind;
    }

    public boolean on() {
        return on;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
