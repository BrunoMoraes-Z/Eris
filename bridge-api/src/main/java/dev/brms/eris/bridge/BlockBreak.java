// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player is about to break a block, fired on the main thread before the block changes. Cancelling
 * leaves the block, its block entity and the player's tool untouched; the platform resends the
 * block to the client as the game does for a cancelled break. Instances are confined to the main
 * thread.
 */
public final class BlockBreak {

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String state;
    private boolean cancelled;
    private int exp;
    private boolean dropItems = true;

    public BlockBreak(
            PlayerBridge player, String worldKey, int x, int y, int z, String state, int exp) {
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.state = state;
        this.exp = exp;
    }

    public PlayerBridge player() {
        return player;
    }

    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The state being broken, in the string form of {@link BlockTypeInfo}. */
    public String state() {
        return state;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    /** The experience the break will drop; the platform writes a changed value back. */
    public int exp() {
        return exp;
    }

    public void exp(int exp) {
        this.exp = exp;
    }

    /** Whether the block drops its items; {@code false} suppresses the drops. */
    public boolean dropItems() {
        return dropItems;
    }

    public void dropItems(boolean dropItems) {
        this.dropItems = dropItems;
    }
}
