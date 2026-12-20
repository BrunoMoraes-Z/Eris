// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A creative-mode player set a slot of the player inventory from the creative menu (the client's
 * set-creative-slot packet), fired on the main thread before the game applies it. Cancelling makes
 * the platform ignore the packet and resend the slot.
 */
public final class InventoryCreative {

    private final PlayerBridge player;
    private final int slot;
    private final ItemSnapshot item;
    private boolean cancelled;

    /**
     * @param slot the menu slot of the player's own screen the client wrote to
     * @param item the stack the client wants there
     */
    public InventoryCreative(PlayerBridge player, int slot, ItemSnapshot item) {
        this.player = player;
        this.slot = slot;
        this.item = item;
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

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
