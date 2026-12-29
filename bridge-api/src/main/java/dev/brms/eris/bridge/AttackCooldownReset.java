// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A hit is about to reset a player's attack cooldown. Main thread; a handler must not retain the
 * instance.
 */
public final class AttackCooldownReset {

    private final PlayerBridge player;
    private final EntityBridge target;
    private final float strength;
    private boolean cancelled;

    public AttackCooldownReset(PlayerBridge player, EntityBridge target, float strength) {
        this.player = Objects.requireNonNull(player, "player");
        this.target = Objects.requireNonNull(target, "target");
        this.strength = strength;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge target() {
        return target;
    }

    public float strength() {
        return strength;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
