// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player's shield is about to be disabled. Main thread; a handler must not retain the instance.
 */
public final class ShieldDisable {

    private final PlayerBridge player;
    private final EntityBridge damager;
    private int ticks;
    private boolean cancelled;

    public ShieldDisable(PlayerBridge player, EntityBridge damager, int ticks) {
        this.player = Objects.requireNonNull(player, "player");
        this.damager = Objects.requireNonNull(damager, "damager");
        this.ticks = ticks;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge damager() {
        return damager;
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

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
