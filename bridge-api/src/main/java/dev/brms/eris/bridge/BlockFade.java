// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A block is about to fade at {@code position}: ice and snow melt, coral dies, farmland and grass
 * turn to dirt, fire goes out, an egg hatches (ADR-064; Bukkit {@code BlockFadeEvent}). Fired
 * before the block changes. A cancel leaves the block as it is.
 *
 * <p>Not {@link Vetoable}: there is no NeoForge event. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class BlockFade {

    private final String worldKey;
    private final BlockCoord position;
    private final Supplier<String> original;
    private String newState;
    private boolean cancelled;

    /**
     * @param newState gives the state the game is about to set, in the command form; called at most
     *     once, on the main thread, and only when a handler reads {@link #newState()}
     */
    public BlockFade(String worldKey, BlockCoord position, Supplier<String> newState) {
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

    /** The state to be set, read-only: Paper ignores an edit everywhere but in one fire path. */
    public String newState() {
        if (newState == null) {
            newState = original.get();
        }
        return newState;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
