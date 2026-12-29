// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player's weapon is about to take an arrow. Main thread; a handler must not retain the instance.
 */
public final class ReadyArrow {

    private final PlayerBridge player;
    private final ItemSnapshot bow;
    private final ItemSnapshot arrow;
    private boolean cancelled;

    public ReadyArrow(PlayerBridge player, ItemSnapshot bow, ItemSnapshot arrow) {
        this.player = Objects.requireNonNull(player, "player");
        this.bow = Objects.requireNonNull(bow, "bow");
        this.arrow = Objects.requireNonNull(arrow, "arrow");
    }

    public PlayerBridge player() {
        return player;
    }

    public ItemSnapshot bow() {
        return bow;
    }

    public ItemSnapshot arrow() {
        return arrow;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
