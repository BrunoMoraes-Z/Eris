// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player selected another hotbar slot (the client's carried-item packet), fired on the main
 * thread before the game applies it. Cancelling makes the platform reset the selection to {@code
 * previous} and resend it.
 */
public final class HeldSlotChange {

    private final PlayerBridge player;
    private final int previous;
    private final int next;
    private boolean cancelled;

    public HeldSlotChange(PlayerBridge player, int previous, int next) {
        this.player = player;
        this.previous = previous;
        this.next = next;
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

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
