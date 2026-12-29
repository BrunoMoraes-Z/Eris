// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A sheep is about to regrow its wool. Main thread; a handler must not retain the instance. */
public final class SheepRegrow {

    private final EntityBridge sheep;
    private boolean cancelled;

    public SheepRegrow(EntityBridge sheep) {
        this.sheep = Objects.requireNonNull(sheep, "sheep");
    }

    public EntityBridge sheep() {
        return sheep;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
