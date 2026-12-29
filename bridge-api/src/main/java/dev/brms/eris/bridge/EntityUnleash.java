// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A lead is about to come off an entity. Main thread; a handler must not retain the instance. */
public final class EntityUnleash {

    /** Why. */
    public enum Reason {
        HOLDER_GONE,
        PLAYER_UNLEASH,
        DISTANCE,
        UNKNOWN
    }

    private final EntityBridge entity;
    private final Reason reason;
    private final Optional<PlayerBridge> player;
    private final boolean offHand;
    private boolean dropLeash;
    private final boolean cancellable;
    private boolean cancelled;

    public EntityUnleash(
            EntityBridge entity,
            Reason reason,
            Optional<PlayerBridge> player,
            boolean offHand,
            boolean dropLeash) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.player = Objects.requireNonNull(player, "player");
        this.offHand = offHand;
        this.dropLeash = dropLeash;
        this.cancellable = player.isPresent() || reason == Reason.DISTANCE;
    }

    public EntityBridge entity() {
        return entity;
    }

    public Reason reason() {
        return reason;
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean dropLeash() {
        return dropLeash;
    }

    public void dropLeash(boolean dropLeash) {
        this.dropLeash = dropLeash;
    }

    /** Whether a player or the distance takes the lead off. */
    public boolean cancellable() {
        return cancellable;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Changes nothing when the event is not {@link #cancellable()}. */
    public void cancelled(boolean cancelled) {
        if (cancellable) {
            this.cancelled = cancelled;
        }
    }
}
