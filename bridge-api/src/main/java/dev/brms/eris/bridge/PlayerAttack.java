// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to attack an entity. Main thread; a handler must not retain the instance. */
public final class PlayerAttack {

    private final PlayerBridge player;
    private final EntityBridge target;
    private final boolean willAttack;
    private final boolean cancellable;
    private boolean cancelled;

    public PlayerAttack(PlayerBridge player, EntityBridge target, boolean willAttack) {
        this.player = Objects.requireNonNull(player, "player");
        this.target = Objects.requireNonNull(target, "target");
        this.willAttack = willAttack;
        this.cancellable = willAttack;
        this.cancelled = !this.cancellable;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge target() {
        return target;
    }

    public boolean willAttack() {
        return willAttack;
    }

    /**
     * Whether the game would attack. A payload where it would not starts cancelled and stays so.
     */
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
