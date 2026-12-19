// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The game is about to disconnect a player who is in the world (play phase). Fired on the main
 * thread before the disconnect packet is sent. The binding may cancel the kick, change the reason
 * the player sees and change the "left the game" message the other players see (empty text
 * suppresses it). The platform ignores {@link #cancelled(boolean)} for kicks that are not optional:
 * a duplicate login (the old connection must go) and a server shutdown (which does not fire at
 * all).
 *
 * <p>The platform wraps {@code ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)}
 * (MixinExtras {@code @WrapMethod}); NeoForge has no event for it. Messages are Minecraft JSON
 * components. Instances are confined to the main thread like {@link PlayerChat}.
 */
public final class PlayerKick {

    private final PlayerBridge player;
    private final KickCause cause;
    private String reasonJson;
    private String leaveMessageJson;
    private boolean cancelled;

    public PlayerKick(
            PlayerBridge player, KickCause cause, String reasonJson, String leaveMessageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.reasonJson = Objects.requireNonNull(reasonJson, "reasonJson");
        this.leaveMessageJson = Objects.requireNonNull(leaveMessageJson, "leaveMessageJson");
    }

    public PlayerBridge player() {
        return player;
    }

    public KickCause cause() {
        return cause;
    }

    /** What the player is told, as a JSON component. */
    public String reasonJson() {
        return reasonJson;
    }

    public void reasonJson(String componentJson) {
        this.reasonJson = Objects.requireNonNull(componentJson, "componentJson");
    }

    /**
     * What the other players are told, as a JSON component; empty or blank text (see {@link
     * PlayerPreLogin}) suppresses the message.
     */
    public String leaveMessageJson() {
        return leaveMessageJson;
    }

    public void leaveMessageJson(String componentJson) {
        this.leaveMessageJson = Objects.requireNonNull(componentJson, "componentJson");
    }

    /**
     * Whether a cancellation is honoured: {@code false} for {@link KickCause#DUPLICATE_LOGIN},
     * where the old connection has to go. {@link #cancelled(boolean)} is then ignored and {@link
     * #cancelled()} stays {@code false}.
     */
    public boolean cancellable() {
        return cause != KickCause.DUPLICATE_LOGIN;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled && cancellable();
    }
}
