// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * TNT is about to be primed. Each of the two Bukkit events has its own cause; an absent one means
 * that the game site does not raise that event. At least one is present. Main thread; a handler
 * must not retain the instance.
 */
public final class TntPrime {

    /** Bukkit's causes. */
    public enum Cause {
        FIRE,
        REDSTONE,
        PLAYER,
        EXPLOSION,
        PROJECTILE,
        BLOCK_BREAK,
        DISPENSER
    }

    /** Paper's reasons. */
    public enum Reason {
        EXPLOSION,
        FIRE,
        ITEM,
        PROJECTILE,
        REDSTONE
    }

    private final BlockRef block;
    private final Optional<Cause> cause;
    private final Optional<Reason> reason;
    private final Optional<EntityBridge> entity;
    private final Optional<BlockRef> sourceBlock;
    private boolean cancelled;

    public TntPrime(
            BlockRef block,
            Optional<Cause> cause,
            Optional<Reason> reason,
            Optional<EntityBridge> entity,
            Optional<BlockRef> sourceBlock) {
        this.block = Objects.requireNonNull(block, "block");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.reason = Objects.requireNonNull(reason, "reason");
        if (cause.isEmpty() && reason.isEmpty()) {
            throw new IllegalArgumentException("a cause or a reason is needed");
        }
        this.entity = Objects.requireNonNull(entity, "entity");
        this.sourceBlock = Objects.requireNonNull(sourceBlock, "sourceBlock");
    }

    public BlockRef block() {
        return block;
    }

    /** For {@code org.bukkit.event.block.TNTPrimeEvent}. */
    public Optional<Cause> cause() {
        return cause;
    }

    /** For the {@code TNTPrimeEvent} of Paper. */
    public Optional<Reason> reason() {
        return reason;
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    public Optional<BlockRef> sourceBlock() {
        return sourceBlock;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
