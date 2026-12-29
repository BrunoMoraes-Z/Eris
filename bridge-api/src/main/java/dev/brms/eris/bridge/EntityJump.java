// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A living entity is about to jump. Main thread; a handler must not retain the instance. */
public final class EntityJump {

    private final LivingEntityBridge entity;
    private boolean cancelled;

    public EntityJump(LivingEntityBridge entity) {
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
