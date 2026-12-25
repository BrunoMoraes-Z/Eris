// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player is about to tame an animal (ADR-050). Bukkit: {@code EntityTameEvent}. Not fired
 * when a mod already refused.
 */
public final class EntityTame {

    private final EntityBridge animal;
    private final PlayerBridge player;
    private boolean cancelled;

    public EntityTame(EntityBridge animal, PlayerBridge player) {
        this.animal = Objects.requireNonNull(animal, "animal");
        this.player = Objects.requireNonNull(player, "player");
    }

    public EntityBridge animal() {
        return animal;
    }

    public PlayerBridge player() {
        return player;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
