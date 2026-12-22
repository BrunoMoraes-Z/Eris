// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Fire is about to spread from {@code source} to {@code position}, fired on the main thread after
 * {@link BlockIgnite} with cause {@code SPREAD} was allowed (ADR-039; Bukkit {@code
 * BlockSpreadEvent}). Only fire fires it today; vines, grass, mushrooms and the other spreading
 * blocks are a later track. A cancel leaves the block as it is.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class BlockSpread {

    private final String worldKey;
    private final BlockCoord position;
    private final BlockCoord source;
    private final Supplier<String> original;
    private String originalText;
    private String replacement;
    private boolean cancelled;

    /**
     * @param newState gives the state the game is about to set, in the command form; called at most
     *     once, on the main thread, and only when a handler reads {@link #newState()}
     */
    public BlockSpread(
            String worldKey, BlockCoord position, BlockCoord source, Supplier<String> newState) {
        this.worldKey = worldKey;
        this.position = position;
        this.source = source;
        this.original = newState;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that changes. */
    public BlockCoord position() {
        return position;
    }

    /** The block it spreads from. */
    public BlockCoord source() {
        return source;
    }

    /** The state to be set: a plugin's replacement, or else the game's own. */
    public String newState() {
        if (replacement != null) {
            return replacement;
        }
        if (originalText == null) {
            originalText = original.get();
        }
        return originalText;
    }

    /** Replaces the state to be set. */
    public void newState(String state) {
        this.replacement = Objects.requireNonNull(state, "state");
    }

    /**
     * Whether a plugin replaced the state. When false the platform sets the game's own state object
     * and no text was parsed.
     */
    public boolean edited() {
        return replacement != null;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
