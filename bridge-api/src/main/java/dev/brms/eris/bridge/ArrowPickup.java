// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player is about to pick up an arrow or a trident that lies in the world (ADR-067; Bukkit
 * {@code PlayerPickupArrowEvent}). It fires only when the projectile may be picked up as an item
 * and the player has room for it, never for the creative-only pickup. A cancel leaves the
 * projectile where it is; the game asks again on the next touch.
 *
 * <p>Bukkit's {@code setFlyAtPlayer} is not here: Paper does not read it for this event.
 *
 * <p>Not {@link Vetoable}: a pickup a mod stopped fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class ArrowPickup {

    private final PlayerBridge player;
    private final EntityBridge arrow;
    private final EntityBridge itemEntity;
    private boolean cancelled;

    /**
     * @param itemEntity an item entity with the stack to give, at the projectile's position; it is
     *     never added to the world and is usable only while the event runs
     */
    public ArrowPickup(PlayerBridge player, EntityBridge arrow, EntityBridge itemEntity) {
        this.player = Objects.requireNonNull(player, "player");
        this.arrow = Objects.requireNonNull(arrow, "arrow");
        this.itemEntity = Objects.requireNonNull(itemEntity, "itemEntity");
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge arrow() {
        return arrow;
    }

    /**
     * The item entity of Bukkit's {@code getItem()}. After the event the platform gives the player
     * the stack this entity holds then, so a handler changes the item by changing the entity.
     */
    public EntityBridge itemEntity() {
        return itemEntity;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
