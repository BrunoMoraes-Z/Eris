// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player's game mode is about to change, fired on the main thread before anything changed
 * and after every mod had its say (ADR-043; Bukkit {@code PlayerGameModeChangeEvent}). A cancel
 * keeps the old mode.
 *
 * <p>Not {@link Vetoable}: a change a mod stopped fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class GameModeChange {

    /** Who asked for the change, mirroring {@code PlayerGameModeChangeEvent.Cause}. */
    public enum Cause {
        PLUGIN,
        COMMAND,
        DEFAULT_GAMEMODE,
        HARDCORE_DEATH,
        /** A mod, or any caller the platform does not know. */
        UNKNOWN
    }

    private final PlayerBridge player;
    private final GameModeKind newMode;
    private final Cause cause;
    private boolean cancelled;

    public GameModeChange(PlayerBridge player, GameModeKind newMode, Cause cause) {
        this.player = Objects.requireNonNull(player, "player");
        this.newMode = Objects.requireNonNull(newMode, "newMode");
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    /** The player; {@link PlayerBridge#gameMode()} still answers the old mode. */
    public PlayerBridge player() {
        return player;
    }

    /** The mode to be set, a mod's change of it included. Read-only, as on Paper. */
    public GameModeKind newMode() {
        return newMode;
    }

    public Cause cause() {
        return cause;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
