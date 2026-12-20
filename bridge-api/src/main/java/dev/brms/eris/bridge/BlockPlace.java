// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player placed a block, fired on the main thread right after the world changed (NeoForge reports
 * placement after the fact). Cancelling makes the platform restore the replaced state, its block
 * entity and the player's item, the way NeoForge reverts a cancelled placement, and resend the
 * block. Instances are confined to the main thread.
 */
public final class BlockPlace {

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String placed;
    private final String replaced;
    private boolean cancelled;

    public BlockPlace(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String placed,
            String replaced) {
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.placed = placed;
        this.replaced = replaced;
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

    /** The state now at the position, in the string form of {@link BlockTypeInfo}. */
    public String placed() {
        return placed;
    }

    /** The state that was there before. */
    public String replaced() {
        return replaced;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
