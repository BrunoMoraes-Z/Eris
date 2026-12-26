// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A plant is about to grow, or an egg to crack, at {@code position} (ADR-064; Bukkit {@code
 * BlockGrowEvent}), fired before the block changes, for natural growth and for bone meal. A cancel
 * leaves the block as it is. Growth into another block of the plant (sugar cane, a melon) names
 * that other block. A plant that spreads is {@link BlockSpread}, a tree {@link StructureGrow}.
 *
 * <p>Not {@link Vetoable}: a growth a mod stopped fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class BlockGrow {

    private final String worldKey;
    private final BlockCoord position;
    private final Supplier<String> original;
    private String originalText;
    private String replacement;
    private boolean cancelled;

    /**
     * @param newState gives the state the game is about to set, in the command form; called at most
     *     once, on the main thread, and only when a handler reads {@link #newState()}
     */
    public BlockGrow(String worldKey, BlockCoord position, Supplier<String> newState) {
        this.worldKey = Objects.requireNonNull(worldKey, "worldKey");
        this.position = Objects.requireNonNull(position, "position");
        this.original = Objects.requireNonNull(newState, "newState");
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that changes. */
    public BlockCoord position() {
        return position;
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
