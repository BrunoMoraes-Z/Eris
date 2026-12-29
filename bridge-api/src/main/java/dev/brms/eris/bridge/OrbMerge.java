// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * Two experience orbs are about to become one. Main thread; a handler must not retain the instance.
 */
public final class OrbMerge {

    private final EntityBridge target;
    private final EntityBridge source;
    private boolean cancelled;

    public OrbMerge(EntityBridge target, EntityBridge source) {
        this.target = Objects.requireNonNull(target, "target");
        this.source = Objects.requireNonNull(source, "source");
    }

    public EntityBridge target() {
        return target;
    }

    public EntityBridge source() {
        return source;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
