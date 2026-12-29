// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The content of a cauldron is about to change. Main thread; a handler must not retain the
 * instance.
 */
public final class CauldronChange {

    /** Why it changes. */
    public enum Reason {
        BUCKET_FILL,
        BUCKET_EMPTY,
        BOTTLE_FILL,
        BOTTLE_EMPTY,
        BANNER_WASH,
        ARMOR_WASH,
        SHULKER_WASH,
        EXTINGUISH,
        EVAPORATE,
        NATURAL_FILL,
        UNKNOWN
    }

    private final BlockRef block;
    private final int oldLevel;
    private String newState;
    private final Optional<EntityBridge> entity;
    private final Reason reason;
    private boolean cancelled;

    public CauldronChange(
            BlockRef block,
            int oldLevel,
            String newState,
            Optional<EntityBridge> entity,
            Reason reason) {
        this.block = Objects.requireNonNull(block, "block");
        this.oldLevel = oldLevel;
        this.newState = Objects.requireNonNull(newState, "newState");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public BlockRef block() {
        return block;
    }

    public int oldLevel() {
        return oldLevel;
    }

    /** The state the cauldron becomes, which also carries the new level. */
    public String newState() {
        return newState;
    }

    public void newState(String newState) {
        this.newState = Objects.requireNonNull(newState, "newState");
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    public Reason reason() {
        return reason;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
