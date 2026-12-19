// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A chat message sent by a player, fired on the main thread before delivery. The binding may
 * rewrite the message or cancel delivery; the platform honours both after the hook returns.
 *
 * <p>Instances are confined to the main thread: the platform creates one per message, hands it to
 * the subscribers and reads the outcome back before returning, so the fields need no
 * synchronisation and must not be kept or shared with other threads.
 *
 * <p>NeoForge mapping (ADR-008, verified against 21.1.268): the platform subscribes to {@code
 * ServerChatEvent} at a fixed priority and fires this hook only when the event has not been
 * cancelled by a mod already. After the hook returns, {@link #cancelled()} becomes {@code
 * setCanceled(true)} on the event and, only when {@link #message()} changed, the new text becomes
 * {@code setMessage(...)}. Leaving an unchanged message alone keeps the decoration other mods
 * applied.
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
