// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player selected another hotbar slot (the client's carried-item packet), fired on the main
 * thread before the game applies it. Cancelling makes the platform reset the selection to {@code
 * previous} and resend it.
 */
public final class HeldSlotChange implements Vetoable {

    private final PlayerBridge player;
    private final int previous;
    private final int next;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public HeldSlotChange(PlayerBridge player, int previous, int next, boolean vetoed) {
        this.player = player;
        this.previous = previous;
        this.next = next;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public HeldSlotChange(PlayerBridge player, int previous, int next) {
        this(player, previous, next, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public int previous() {
        return previous;
    }

    public int next() {
        return next;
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
