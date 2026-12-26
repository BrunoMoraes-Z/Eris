// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;

/**
 * The blocks one action is about to set (ADR-064), each position once, in the order the game set
 * them. While the plugins are asked, the world still holds what was there before. A handler edits
 * by index, never by structure, so the platform can map every edit to its own record of the change:
 * {@link #remove} leaves a block as it was, {@link #replace} sets another state.
 *
 * <p>State texts are built on the first read, so a listener that only looks at positions costs no
 * formatting. Main-thread confined: not retained.
 */
public final class BlockChanges {

    private final List<BlockCoord> positions;
    private final IntFunction<String> states;
    private String[] texts;
    private String[] replacements;
    private BitSet removed;

    /**
     * @param positions the positions, not modified afterwards
     * @param states gives the state to be set at an index, in the string form of {@link
     *     BlockTypeInfo}; called at most once per index, on the main thread
     */
    public BlockChanges(List<BlockCoord> positions, IntFunction<String> states) {
        this.positions = Objects.requireNonNull(positions, "positions");
        this.states = Objects.requireNonNull(states, "states");
    }

    /** How many blocks the game wants to set; fixed, removals do not change it. */
    public int size() {
        return positions.size();
    }

    public BlockCoord position(int index) {
        return positions.get(index);
    }

    /** The state to be set at {@code index}: a plugin's replacement, or else the game's own. */
    public String state(int index) {
        String replacement = replacement(index);
        if (replacement != null) {
            return replacement;
        }
        if (texts == null) {
            texts = new String[size()];
        }
        if (texts[index] == null) {
            texts[index] = states.apply(index);
        }
        return texts[index];
    }

    /** Leaves the block at {@code index} as it was before. */
    public void remove(int index) {
        Objects.checkIndex(index, size());
        if (removed == null) {
            removed = new BitSet(size());
        }
        removed.set(index);
    }

    public boolean isRemoved(int index) {
        Objects.checkIndex(index, size());
        return removed != null && removed.get(index);
    }

    /** Sets another state at {@code index}; a removed block stays removed. */
    public void replace(int index, String state) {
        Objects.checkIndex(index, size());
        Objects.requireNonNull(state, "state");
        if (replacements == null) {
            replacements = new String[size()];
        }
        replacements[index] = state;
    }

    /** The replacement at {@code index}, or {@code null} when the game's own state is set. */
    public String replacement(int index) {
        Objects.checkIndex(index, size());
        return replacements == null ? null : replacements[index];
    }

    /** Whether any block was removed or replaced. */
    public boolean edited() {
        return removed != null || replacements != null;
    }
}
