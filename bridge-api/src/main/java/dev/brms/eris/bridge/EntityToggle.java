// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to start or stop gliding or swimming. Main thread; a handler must not retain
 * the instance.
 */
public final class EntityToggle {

    private final LivingEntityBridge entity;
    private final boolean on;
    private boolean cancelled;

    public EntityToggle(LivingEntityBridge entity, boolean on) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.on = on;
    }

    public LivingEntityBridge entity() {
        return entity;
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
