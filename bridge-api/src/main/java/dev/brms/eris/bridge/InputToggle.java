// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to start or stop sneaking, sprinting or flying. Main thread; a handler must not
 * retain the instance.
 */
public final class InputToggle {

    /** What is toggled. */
    public enum Kind {
        SNEAK,
        SPRINT,
        FLIGHT
    }

    private final PlayerBridge player;
    private final Kind kind;
    private final boolean on;
    private boolean cancelled;

    public InputToggle(PlayerBridge player, Kind kind, boolean on) {
        this.player = Objects.requireNonNull(player, "player");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.on = on;
    }

    public PlayerBridge player() {
        return player;
    }

    public Kind kind() {
        return kind;
    }

    public boolean on() {
        return on;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
