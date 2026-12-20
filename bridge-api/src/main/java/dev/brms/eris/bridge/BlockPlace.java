// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player placed a block, fired on the main thread right after the world changed (NeoForge reports
 * placement after the fact). Cancelling makes the platform restore the replaced state, its block
 * entity and the player's item, the way NeoForge reverts a cancelled placement, and resend the
 * block. Instances are confined to the main thread.
 */
public final class BlockPlace implements Vetoable {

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
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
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
            boolean offHand,
            boolean vetoed) {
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
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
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
        this(
                player, worldKey, x, y, z, placed, replaced, againstX, againstY, againstZ, item,
                offHand, false);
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

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
