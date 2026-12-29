// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to launch a projectile from an item. Main thread; a handler must not retain the
 * instance.
 */
public final class ProjectileLaunch {

    private final PlayerBridge player;
    private final EntityBridge projectile;
    private final LiveStack item;
    private boolean consume;
    private final boolean elytraBoost;
    private final boolean offHand;
    private boolean cancelled;

    public ProjectileLaunch(
            PlayerBridge player,
            EntityBridge projectile,
            LiveStack item,
            boolean consume,
            boolean elytraBoost,
            boolean offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.projectile = Objects.requireNonNull(projectile, "projectile");
        this.item = Objects.requireNonNull(item, "item");
        this.consume = consume;
        this.elytraBoost = elytraBoost;
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge projectile() {
        return projectile;
    }

    public LiveStack item() {
        return item;
    }

    /** Whether the item is used up. */
    public boolean consume() {
        return consume;
    }

    public void consume(boolean consume) {
        this.consume = consume;
    }

    /** A rocket that boosts a gliding player. */
    public boolean elytraBoost() {
        return elytraBoost;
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
