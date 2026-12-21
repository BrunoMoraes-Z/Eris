// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player finished joining and is in the world. Fired on the main thread, after the game added the
 * player to its list and before the join line is broadcast. The binding may change the join message
 * (ADR-034); it is a Minecraft JSON component, null or blank meaning no message. Confined to the
 * main thread like {@link PlayerKick}.
 */
public final class PlayerJoin {

    private final PlayerBridge player;
    private String joinMessageJson;

    /** No default message (null). */
    public PlayerJoin(PlayerBridge player) {
        this(player, null);
    }

    public PlayerJoin(PlayerBridge player, String defaultJoinMessageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.joinMessageJson = defaultJoinMessageJson;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The line broadcast to everyone, as a JSON component; null or blank means no message. */
    public String joinMessageJson() {
        return joinMessageJson;
    }

    // ADR-034 track 4
    public void joinMessageJson(String componentJson) {
        this.joinMessageJson = componentJson;
    }
}
