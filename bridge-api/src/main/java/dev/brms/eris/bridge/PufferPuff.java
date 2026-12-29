// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A pufferfish is about to change its size. Main thread; a handler must not retain the instance.
 */
public final class PufferPuff {

    private final EntityBridge fish;
    private final int newState;
    private boolean cancelled;

    public PufferPuff(EntityBridge fish, int newState) {
        this.fish = Objects.requireNonNull(fish, "fish");
        this.newState = newState;
    }

    public EntityBridge fish() {
        return fish;
    }

    public int newState() {
        return newState;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
