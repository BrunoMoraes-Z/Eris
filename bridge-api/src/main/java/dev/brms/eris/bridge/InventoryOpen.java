// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player opened a container, fired on the main thread. Cancelling closes it again; NeoForge's
 * {@code PlayerContainerEvent.Open} cannot veto, so the difference from Paper (the screen never
 * opens) is one tick of the open packet, recorded in ADR-020.
 */
public final class InventoryOpen implements Vetoable {

    private final PlayerBridge player;
    private final InventoryBridge top;
    private final String legacyTitle;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public InventoryOpen(
            PlayerBridge player, InventoryBridge top, String legacyTitle, boolean vetoed) {
        this.player = player;
        this.top = top;
        this.legacyTitle = legacyTitle;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public InventoryOpen(PlayerBridge player, InventoryBridge top, String legacyTitle) {
        this(player, top, legacyTitle, false);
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
