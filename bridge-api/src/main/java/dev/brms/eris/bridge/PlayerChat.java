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
public final class PlayerChat implements Vetoable {

    private final PlayerBridge player;
    private String message;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public PlayerChat(PlayerBridge player, String message, boolean vetoed) {
        this.player = player;
        this.message = message;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public PlayerChat(PlayerBridge player, String message) {
        this(player, message, false);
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
