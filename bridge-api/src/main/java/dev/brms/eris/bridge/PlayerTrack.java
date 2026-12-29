// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to be shown to a player. Main thread; a handler must not retain the instance.
 */
public final class PlayerTrack {

    private final PlayerBridge player;
    private final EntityBridge entity;
    private boolean cancelled;

    public PlayerTrack(PlayerBridge player, EntityBridge entity) {
        this.player = Objects.requireNonNull(player, "player");
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge entity() {
        return entity;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
