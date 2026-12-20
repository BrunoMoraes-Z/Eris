// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player is about to break a block, fired on the main thread before the block changes. Cancelling
 * leaves the block, its block entity and the player's tool untouched; the platform resends the
 * block to the client as the game does for a cancelled break. Instances are confined to the main
 * thread.
 */
public final class BlockBreak implements Vetoable {

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String state;
    private final boolean vetoed;
    private boolean cancelled;
    private int exp;
    private boolean dropItems = true;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public BlockBreak(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String state,
            int exp,
            boolean vetoed) {
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.state = state;
        this.exp = exp;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public BlockBreak(
            PlayerBridge player, String worldKey, int x, int y, int z, String state, int exp) {
        this(player, worldKey, x, y, z, state, exp, false);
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
