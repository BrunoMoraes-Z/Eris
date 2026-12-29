// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An enderman is about to teleport away. Main thread; a handler must not retain the instance. */
public final class EndermanEscape {

    /** Why. */
    public enum Reason {
        RUNAWAY,
        INDIRECT,
        CRITICAL_HIT,
        STARE,
        DROWN
    }

    private final EntityBridge enderman;
    private final Reason reason;
    private boolean cancelled;

    public EndermanEscape(EntityBridge enderman, Reason reason) {
        this.enderman = Objects.requireNonNull(enderman, "enderman");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public EntityBridge enderman() {
        return enderman;
    }

    public Reason reason() {
        return reason;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
