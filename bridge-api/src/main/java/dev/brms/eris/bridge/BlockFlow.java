// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A fluid is about to flow one block down or sideways, fired on the main thread for every flowing
 * fluid, mod fluids included (ADR-039; Bukkit {@code BlockFromToEvent}). It fires only when the
 * game decided that the fluid can flow there, so a settled fluid fires nothing.
 *
 * <p>A cancel keeps the target as it is. A cancelled flow {@link BlockSide#DOWN} also ends the
 * spread of that tick, as on Paper: the fluid does not go sideways instead.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Hot path: the payload holds coordinates only.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class BlockFlow {

    private final String worldKey;
    private final BlockCoord source;
    private final BlockSide direction;
    private boolean cancelled;

    public BlockFlow(String worldKey, BlockCoord source, BlockSide direction) {
        this.worldKey = worldKey;
        this.source = source;
        this.direction = direction;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The fluid block it flows from. */
    public BlockCoord source() {
        return source;
    }

    /** Where it flows: down or one of the four horizontal sides. */
    public BlockSide direction() {
        return direction;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
