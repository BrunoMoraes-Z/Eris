// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player opened a container, fired on the main thread. Cancelling closes it again; NeoForge's
 * {@code PlayerContainerEvent.Open} cannot veto, so the difference from Paper (the screen never
 * opens) is one tick of the open packet, recorded in ADR-020.
 */
public final class InventoryOpen {

    private final PlayerBridge player;
    private final InventoryBridge top;
    private final String legacyTitle;
    private boolean cancelled;

    public InventoryOpen(PlayerBridge player, InventoryBridge top, String legacyTitle) {
        this.player = player;
        this.top = top;
        this.legacyTitle = legacyTitle;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The container above the player inventory. */
    public InventoryBridge top() {
        return top;
    }

    public String legacyTitle() {
        return legacyTitle;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
