// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to tire. Main thread; a handler must not retain the instance. */
public final class Exhaustion {

    /** Why. */
    public enum Reason {
        BLOCK_MINED,
        HUNGER_EFFECT,
        DAMAGED,
        ATTACK,
        JUMP_SPRINT,
        JUMP,
        SWIM,
        WALK_UNDERWATER,
        WALK_ON_WATER,
        SPRINT,
        CROUCH,
        WALK,
        REGEN,
        UNKNOWN
    }

    private final PlayerBridge player;
    private final Reason reason;
    private float amount;
    private boolean cancelled;

    public Exhaustion(PlayerBridge player, Reason reason, float amount) {
        this.player = Objects.requireNonNull(player, "player");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.amount = amount;
    }

    public PlayerBridge player() {
        return player;
    }

    public Reason reason() {
        return reason;
    }

    public float amount() {
        return amount;
    }

    public void amount(float amount) {
        this.amount = amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
