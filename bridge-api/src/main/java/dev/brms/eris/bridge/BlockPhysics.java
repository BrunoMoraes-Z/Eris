// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A block is about to react to a change next to it (ADR-071; Bukkit {@code BlockPhysicsEvent}).
 * Every neighbour update passes here, so the state text is built on the first read. Main thread; a
 * handler must not retain the instance.
 */
public final class BlockPhysics {

    private final BlockRef block;
    private final BlockRef source;
    private Supplier<String> states;
    private String changed;
    private boolean cancelled;

    /**
     * @param changed gives the changed state, in the string form of {@link BlockTypeInfo}; called
     *     at most once, on the main thread
     */
    public BlockPhysics(BlockRef block, Supplier<String> changed, BlockRef source) {
        this.block = Objects.requireNonNull(block, "block");
        this.states = Objects.requireNonNull(changed, "changed");
        this.source = Objects.requireNonNull(source, "source");
    }

    public BlockRef block() {
        return block;
    }

    /**
     * The state the event reports: that of {@link #block()} itself, as the update finds it; after a
     * block change, its new state.
     */
    public String changed() {
        if (changed == null) {
            changed = states.get();
            states = null;
        }
        return changed;
    }

    /** The block that changed. */
    public BlockRef source() {
        return source;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
