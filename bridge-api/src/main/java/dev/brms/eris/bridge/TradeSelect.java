// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to select a trade (ADR-070). */
public final class TradeSelect {

    private final PlayerBridge player;
    private final OpenView view;
    private final int index;
    private boolean cancelled;

    public TradeSelect(PlayerBridge player, OpenView view, int index) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.index = index;
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    public int index() {
        return index;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
