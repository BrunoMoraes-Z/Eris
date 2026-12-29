// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A firework rocket is about to explode. Main thread; a handler must not retain the instance. */
public final class FireworkExplode {

    private final EntityBridge firework;
    private boolean cancelled;

    public FireworkExplode(EntityBridge firework) {
        this.firework = Objects.requireNonNull(firework, "firework");
    }

    public EntityBridge firework() {
        return firework;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
