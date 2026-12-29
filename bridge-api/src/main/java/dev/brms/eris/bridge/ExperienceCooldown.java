// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player's delay before the next orb is about to be set. Main thread; a handler must not retain
 * the instance.
 */
public final class ExperienceCooldown {

    /** Who sets it. */
    public enum Reason {
        PICKUP_ORB,
        PLUGIN
    }

    private final PlayerBridge player;
    private final Reason reason;
    private int ticks;

    public ExperienceCooldown(PlayerBridge player, Reason reason, int ticks) {
        this.player = Objects.requireNonNull(player, "player");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.ticks = ticks;
    }

    public PlayerBridge player() {
        return player;
    }

    public Reason reason() {
        return reason;
    }

    public int ticks() {
        return ticks;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void ticks(int ticks) {
        if (ticks != this.ticks) {
            this.ticks = Math.max(0, ticks);
        }
    }
}
