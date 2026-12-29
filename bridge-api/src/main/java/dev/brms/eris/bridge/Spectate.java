// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to change the entity watched as a spectator. Main thread; a handler must not
 * retain the instance.
 */
public final class Spectate {

    private final PlayerBridge player;
    private final Optional<EntityBridge> previous;
    private final Optional<EntityBridge> next;
    private boolean cancelled;

    public Spectate(
            PlayerBridge player, Optional<EntityBridge> previous, Optional<EntityBridge> next) {
        this.player = Objects.requireNonNull(player, "player");
        this.previous = Objects.requireNonNull(previous, "previous");
        this.next = Objects.requireNonNull(next, "next");
    }

    public PlayerBridge player() {
        return player;
    }

    /** Empty when the player watched no entity. */
    public Optional<EntityBridge> previous() {
        return previous;
    }

    /** Empty when the player stops watching. */
    public Optional<EntityBridge> next() {
        return next;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
