// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A movement packet was refused by the game. Main thread; a handler must not retain the instance.
 */
public final class PlayerFailMove {

    /** Why the game refuses. */
    public enum Reason {
        MOVED_INTO_UNLOADED_CHUNK,
        MOVED_TOO_QUICKLY,
        MOVED_WRONGLY,
        CLIPPED_INTO_BLOCK
    }

    private final PlayerBridge player;
    private final Reason reason;
    private final LocationRecord from;
    private final LocationRecord to;
    private boolean allowed;
    private boolean logWarning;

    public PlayerFailMove(
            PlayerBridge player,
            Reason reason,
            LocationRecord from,
            LocationRecord to,
            boolean allowed,
            boolean logWarning) {
        this.player = Objects.requireNonNull(player, "player");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.allowed = allowed;
        this.logWarning = logWarning;
    }

    public PlayerBridge player() {
        return player;
    }

    public Reason reason() {
        return reason;
    }

    public LocationRecord from() {
        return from;
    }

    public LocationRecord to() {
        return to;
    }

    /** Whether the move is accepted after all. */
    public boolean allowed() {
        return allowed;
    }

    public void allowed(boolean allowed) {
        this.allowed = allowed;
    }

    public boolean logWarning() {
        return logWarning;
    }

    public void logWarning(boolean logWarning) {
        this.logWarning = logWarning;
    }
}
