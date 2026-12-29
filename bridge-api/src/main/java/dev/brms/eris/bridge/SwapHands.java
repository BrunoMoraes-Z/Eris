// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to swap the hands. Main thread; a handler must not retain the instance. */
public final class SwapHands {

    private final PlayerBridge player;
    private ItemSnapshot mainHand;
    private ItemSnapshot offHand;
    private boolean cancelled;

    public SwapHands(PlayerBridge player, ItemSnapshot mainHand, ItemSnapshot offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.mainHand = Objects.requireNonNull(mainHand, "mainHand");
        this.offHand = Objects.requireNonNull(offHand, "offHand");
    }

    public PlayerBridge player() {
        return player;
    }

    /** What the main hand gets. */
    public ItemSnapshot mainHand() {
        return mainHand;
    }

    public void mainHand(ItemSnapshot mainHand) {
        this.mainHand = Objects.requireNonNull(mainHand, "mainHand");
    }

    /** What the off hand gets. */
    public ItemSnapshot offHand() {
        return offHand;
    }

    public void offHand(ItemSnapshot offHand) {
        this.offHand = Objects.requireNonNull(offHand, "offHand");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
