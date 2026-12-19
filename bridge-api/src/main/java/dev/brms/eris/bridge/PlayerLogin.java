// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.net.InetAddress;
import java.util.Objects;

/**
 * A player is about to be placed in the world: the game object exists, but the player is not in the
 * player list, and the game has already decided whether bans, the whitelist or the player limit
 * refuse the login. Fired on the main thread. The binding may keep that verdict, turn it into
 * {@link LoginResult#ALLOWED} (a full server that lets a VIP in) or refuse a player the game
 * accepted. The {@link PlayerBridge} is the same object the join hook will deliver later, so state
 * a plugin attaches to it now is still there when the player joins.
 *
 * <p>Instances are confined to the main thread like {@link PlayerChat}.
 *
 * <p>The platform fires it in the configuration phase, right before the game places the player
 * (vanilla checks the same conditions again there); while plugins run, the earlier check in the
 * login phase is postponed to this point so that the verdict can be overridden.
 */
public final class PlayerLogin {

    private final PlayerBridge player;
    private final InetAddress address;
    private final String hostname;
    private final LoginResult gameResult;
    private final String gameMessageJson;
    private LoginResult result;
    private String messageJson;

    /**
     * @param gameResult the game's own verdict
     * @param gameMessageJson the game's refusal message as JSON, empty when it accepted
     */
    public PlayerLogin(
            PlayerBridge player,
            InetAddress address,
            String hostname,
            LoginResult gameResult,
            String gameMessageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.address = address;
        this.hostname = Objects.requireNonNull(hostname, "hostname");
        this.gameResult = Objects.requireNonNull(gameResult, "gameResult");
        this.gameMessageJson = Objects.requireNonNull(gameMessageJson, "gameMessageJson");
        this.result = gameResult;
        this.messageJson = gameMessageJson;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The remote address, or {@code null} for an in-memory connection. */
    public InetAddress address() {
        return address;
    }

    public String hostname() {
        return hostname;
    }

    /** The game's own verdict, before any plugin changed it. */
    public LoginResult gameResult() {
        return gameResult;
    }

    /** The game's own refusal message as JSON, empty when it accepted. */
    public String gameMessageJson() {
        return gameMessageJson;
    }

    public LoginResult result() {
        return result;
    }

    public void result(LoginResult result) {
        this.result = Objects.requireNonNull(result, "result");
    }

    /**
     * The refusal message as a Minecraft JSON component; empty or blank text means "the game's
     * default".
     */
    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String componentJson) {
        this.messageJson = Objects.requireNonNull(componentJson, "componentJson");
    }
}
