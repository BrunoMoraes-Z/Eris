// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to swing an arm. Main thread; a handler must not retain the instance. */
public final class ArmSwing {

    private final PlayerBridge player;
    private final boolean offHand;
    private boolean cancelled;

    public ArmSwing(PlayerBridge player, boolean offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
