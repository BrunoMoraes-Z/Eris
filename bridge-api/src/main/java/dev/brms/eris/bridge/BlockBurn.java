// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Fire is about to destroy the block at {@code position}, fired on the main thread after the random
 * roll succeeded and before the block is told it caught fire (ADR-039; Bukkit {@code
 * BlockBurnEvent}), so a cancel also keeps TNT and mod blocks from reacting. The handler may change
 * blocks, the igniting fire included: the platform reads the world again afterwards.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class BlockBurn {

    private final String worldKey;
    private final BlockCoord position;
    private final BlockCoord source;
    private boolean cancelled;

    public BlockBurn(String worldKey, BlockCoord position, BlockCoord source) {
        this.worldKey = worldKey;
        this.position = position;
        this.source = source;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that burns. */
    public BlockCoord position() {
        return position;
    }

    /** The fire that burns it. */
    public BlockCoord source() {
        return source;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
