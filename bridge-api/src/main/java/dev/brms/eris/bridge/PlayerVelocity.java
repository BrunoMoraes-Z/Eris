// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A velocity is about to be sent to a player. Main thread; a handler must not retain the instance.
 */
public final class PlayerVelocity {

    private final PlayerBridge player;
    private Vec3d velocity;
    private boolean cancelled;

    public PlayerVelocity(PlayerBridge player, Vec3d velocity) {
        this.player = Objects.requireNonNull(player, "player");
        this.velocity = Objects.requireNonNull(velocity, "velocity");
    }

    public PlayerBridge player() {
        return player;
    }

    public Vec3d velocity() {
        return velocity;
    }

    public void velocity(Vec3d velocity) {
        this.velocity = Objects.requireNonNull(velocity, "velocity");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
