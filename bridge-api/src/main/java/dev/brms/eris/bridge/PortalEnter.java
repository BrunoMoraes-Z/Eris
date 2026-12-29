// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An entity is inside a portal block. Main thread; a handler must not retain the instance. */
public final class PortalEnter {

    /** The portal. */
    public enum Type {
        NETHER,
        ENDER,
        END_GATEWAY,
        CUSTOM
    }

    private final EntityBridge entity;
    private final BlockRef block;
    private final Type type;
    private boolean cancelled;

    public PortalEnter(EntityBridge entity, BlockRef block, Type type) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.block = Objects.requireNonNull(block, "block");
        this.type = Objects.requireNonNull(type, "type");
    }

    public EntityBridge entity() {
        return entity;
    }

    public BlockRef block() {
        return block;
    }

    public Type type() {
        return type;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
