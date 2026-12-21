// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is leaving and is still reachable through {@link GameBridge#onlinePlayers()}. Fired on
 * the main thread before the quit line is broadcast. The binding may change the quit message
 * (ADR-034); it is a Minecraft JSON component, null or blank meaning no message. Confined to the
 * main thread like {@link PlayerKick}.
 */
public final class PlayerQuit {

    private final PlayerBridge player;
    private String quitMessageJson;

    /** No default message (null). */
    public PlayerQuit(PlayerBridge player) {
        this(player, null);
    }

    public PlayerQuit(PlayerBridge player, String defaultQuitMessageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.quitMessageJson = defaultQuitMessageJson;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The line broadcast to everyone, as a JSON component; null or blank means no message. */
    public String quitMessageJson() {
        return quitMessageJson;
    }

    // ADR-034 track 4
    public void quitMessageJson(String componentJson) {
        this.quitMessageJson = componentJson;
    }
}
