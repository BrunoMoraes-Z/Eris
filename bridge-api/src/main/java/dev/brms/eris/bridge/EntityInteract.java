// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A player right-clicked an entity, fired on the main thread before the entity reacts. Cancelling
 * leaves the entity untouched. {@code at} is the click position relative to the entity for the "at
 * entity" interaction (armor stands and any entity the client targets precisely), {@code null} for
 * the plain one. Real players only (ADR-016's safe default).
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityInteract {

    private final PlayerBridge player;
    private final EntityBridge target;
    private final boolean offHand;
    private final Optional<Vec3d> at;
    private final ItemSnapshot item;
    private boolean cancelled;

    public EntityInteract(
            PlayerBridge player,
            EntityBridge target,
            boolean offHand,
            Optional<Vec3d> at,
            ItemSnapshot item) {
        this.player = player;
        this.target = target;
        this.offHand = offHand;
        this.at = at;
        this.item = item;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge target() {
        return target;
    }

    public boolean offHand() {
        return offHand;
    }

    /** The click position relative to the entity; empty for the plain interaction. */
    public Optional<Vec3d> at() {
        return at;
    }

    public ItemSnapshot item() {
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
