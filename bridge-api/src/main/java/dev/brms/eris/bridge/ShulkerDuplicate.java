// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A shulker is about to make another. Main thread; a handler must not retain the instance. */
public final class ShulkerDuplicate {

    private final EntityBridge child;
    private final EntityBridge parent;
    private boolean cancelled;

    public ShulkerDuplicate(EntityBridge child, EntityBridge parent) {
        this.child = Objects.requireNonNull(child, "child");
        this.parent = Objects.requireNonNull(parent, "parent");
    }

    public EntityBridge child() {
        return child;
    }

    public EntityBridge parent() {
        return parent;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
