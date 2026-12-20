// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A creative-mode player set a slot of the player inventory from the creative menu (the client's
 * set-creative-slot packet), fired on the main thread before the game applies it. Cancelling makes
 * the platform ignore the packet and resend the slot.
 */
public final class InventoryCreative implements Vetoable {

    private final PlayerBridge player;
    private final int slot;
    private final ItemSnapshot item;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * @param slot the menu slot of the player's own screen the client wrote to
     * @param item the stack the client wants there
     */
    public InventoryCreative(PlayerBridge player, int slot, ItemSnapshot item, boolean vetoed) {
        this.player = player;
        this.slot = slot;
        this.item = item;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public InventoryCreative(PlayerBridge player, int slot, ItemSnapshot item) {
        this(player, slot, item, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public int slot() {
        return slot;
    }

    public ItemSnapshot item() {
        return item;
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
