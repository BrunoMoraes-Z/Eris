// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to leash an entity. Main thread; a handler must not retain the instance. */
public final class EntityLeash {

    private final EntityBridge entity;
    private final EntityBridge holder;
    private final PlayerBridge player;
    private final boolean offHand;
    private boolean cancelled;

    public EntityLeash(
            EntityBridge entity, EntityBridge holder, PlayerBridge player, boolean offHand) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.holder = Objects.requireNonNull(holder, "holder");
        this.player = Objects.requireNonNull(player, "player");
        this.offHand = offHand;
    }

    public EntityBridge entity() {
        return entity;
    }

    public EntityBridge holder() {
        return holder;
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
