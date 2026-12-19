// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A chat message sent by a player, fired on the main thread before delivery. The binding may
 * rewrite the message or cancel delivery; the platform honours both after the hook returns.
 */
public final class PlayerChat {

    private final PlayerBridge player;
    private String message;
    private boolean cancelled;

    public PlayerChat(PlayerBridge player, String message) {
        this.player = player;
        this.message = message;
    }

    public PlayerBridge player() {
        return player;
    }

    public String message() {
        return message;
    }

    public void message(String message) {
        this.message = message;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
