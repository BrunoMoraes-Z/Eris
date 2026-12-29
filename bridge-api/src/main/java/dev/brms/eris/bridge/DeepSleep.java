// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A sleeping player is about to count as sleeping deeply. Main thread; a handler must not retain
 * the instance.
 */
public final class DeepSleep {

    private final PlayerBridge player;
    private boolean cancelled;

    public DeepSleep(PlayerBridge player) {
        this.player = Objects.requireNonNull(player, "player");
    }

    public PlayerBridge player() {
        return player;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
