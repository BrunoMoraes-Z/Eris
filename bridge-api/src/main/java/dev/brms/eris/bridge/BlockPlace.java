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
    private final int againstX;
    private final int againstY;
    private final int againstZ;
    private final ItemSnapshot item;
    private final boolean offHand;
    private boolean cancelled;

    public BlockPlace(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String placed,
            String replaced,
            int againstX,
            int againstY,
            int againstZ,
            ItemSnapshot item,
            boolean offHand) {
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.placed = placed;
        this.replaced = replaced;
        this.againstX = againstX;
        this.againstY = againstY;
        this.againstZ = againstZ;
        this.item = item;
        this.offHand = offHand;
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

    /** The block the new one was placed against (X), found among the six neighbours. */
    public int againstX() {
        return againstX;
    }

    public int againstY() {
        return againstY;
    }

    public int againstZ() {
        return againstZ;
    }

    /** The stack the player placed from, with the count it had before the placement. */
    public ItemSnapshot item() {
        return item;
    }

    /** Whether the off hand held the stack. */
    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
