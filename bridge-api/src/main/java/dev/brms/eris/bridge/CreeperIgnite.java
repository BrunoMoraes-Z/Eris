// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A creeper's fuse is about to be lit or put out. Main thread; a handler must not retain the
 * instance.
 */
public final class CreeperIgnite {

    private final EntityBridge creeper;
    private boolean ignited;
    private boolean cancelled;

    public CreeperIgnite(EntityBridge creeper, boolean ignited) {
        this.creeper = Objects.requireNonNull(creeper, "creeper");
        this.ignited = ignited;
    }

    public EntityBridge creeper() {
        return creeper;
    }

    public boolean ignited() {
        return ignited;
    }

    public void ignited(boolean ignited) {
        this.ignited = ignited;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
