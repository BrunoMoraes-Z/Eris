// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Two fluids are about to turn a block into a solid one (stone, cobblestone, obsidian, basalt or a
 * mod fluid's own result), fired on the main thread before the block changes (ADR-039; Bukkit
 * {@code BlockFormEvent}). It is read from the result of NeoForge's {@code FluidPlaceBlockEvent},
 * after every mod listener, so a state a mod chose is what {@link #newState()} answers. A cancel
 * leaves the block as it is. Snow, ice, concrete powder and copper ageing are a later track.
 *
 * <p>Not {@link Vetoable}: NeoForge ignores a cancel of that event. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class BlockForm {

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
    public BlockForm(String worldKey, BlockCoord position, Supplier<String> newState) {
        this.worldKey = worldKey;
        this.position = position;
        this.original = newState;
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
