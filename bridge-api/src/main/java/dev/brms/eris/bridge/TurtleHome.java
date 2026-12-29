// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A turtle is about to head home. The goal asks repeatedly. Main thread; a handler must not retain
 * the instance.
 */
public final class TurtleHome {

    private final EntityBridge turtle;
    private boolean cancelled;

    public TurtleHome(EntityBridge turtle) {
        this.turtle = Objects.requireNonNull(turtle, "turtle");
    }

    public EntityBridge turtle() {
        return turtle;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
