// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The arrows stuck in an entity are about to change. Main thread; a handler must not retain the
 * instance.
 */
public final class BodyArrows {

    private final LivingEntityBridge entity;
    private final int oldCount;
    private int newCount;
    private final boolean reset;
    private boolean cancelled;

    public BodyArrows(LivingEntityBridge entity, int oldCount, int newCount, boolean reset) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.oldCount = oldCount;
        this.newCount = newCount;
        this.reset = reset;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public int oldCount() {
        return oldCount;
    }

    public int newCount() {
        return newCount;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void newCount(int newCount) {
        if (newCount != this.newCount) {
            this.newCount = Math.max(0, newCount);
        }
    }

    public boolean reset() {
        return reset;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
