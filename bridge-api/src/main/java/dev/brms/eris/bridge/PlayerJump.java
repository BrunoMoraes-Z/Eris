// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player jumps. A plugin may change where the player is put back. Main thread; a handler must not
 * retain the instance.
 */
public final class PlayerJump {

    private final PlayerBridge player;
    private LocationRecord from;
    private final LocationRecord to;
    private boolean cancelled;

    public PlayerJump(PlayerBridge player, LocationRecord from, LocationRecord to) {
        this.player = Objects.requireNonNull(player, "player");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
    }

    public PlayerBridge player() {
        return player;
    }

    public LocationRecord from() {
        return from;
    }

    public void from(LocationRecord from) {
        this.from = Objects.requireNonNull(from, "from");
    }

    public LocationRecord to() {
        return to;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
