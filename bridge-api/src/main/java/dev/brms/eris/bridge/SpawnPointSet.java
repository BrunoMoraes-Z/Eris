// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player's respawn point is about to change. Main thread; a handler must not retain the instance.
 */
public final class SpawnPointSet {

    /** Why. The two Bukkit events share it. */
    public enum Cause {
        BED,
        RESPAWN_ANCHOR,
        PLAYER_RESPAWN,
        COMMAND,
        PLUGIN,
        RESET,
        UNKNOWN
    }

    private final PlayerBridge player;
    private final Cause cause;
    private Optional<LocationRecord> location;
    private boolean forced;
    private boolean notifyPlayer;
    private Optional<String> messageJson;
    private boolean cancelled;

    public SpawnPointSet(
            PlayerBridge player,
            Cause cause,
            Optional<LocationRecord> location,
            boolean forced,
            boolean notifyPlayer,
            Optional<String> messageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.location = Objects.requireNonNull(location, "location");
        this.forced = forced;
        this.notifyPlayer = notifyPlayer;
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public PlayerBridge player() {
        return player;
    }

    public Cause cause() {
        return cause;
    }

    /** Empty removes it. */
    public Optional<LocationRecord> location() {
        return location;
    }

    public void location(Optional<LocationRecord> location) {
        this.location = Objects.requireNonNull(location, "location");
    }

    public boolean forced() {
        return forced;
    }

    public void forced(boolean forced) {
        this.forced = forced;
    }

    public boolean notifyPlayer() {
        return notifyPlayer;
    }

    public void notifyPlayer(boolean notifyPlayer) {
        this.notifyPlayer = notifyPlayer;
    }

    /** What the player reads. */
    public Optional<String> messageJson() {
        return messageJson;
    }

    public void messageJson(Optional<String> messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
