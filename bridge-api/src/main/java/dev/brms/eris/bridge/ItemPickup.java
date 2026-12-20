// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player is about to pick up an item entity, fired on the main thread. NeoForge: {@code
 * ItemEntityPickupEvent.Pre}. Cancelling leaves the item on the ground.
 */
public final class ItemPickup {

    private final PlayerBridge player;
    private final EntityBridge itemEntity;
    private final ItemSnapshot stack;
    private boolean cancelled;

    public ItemPickup(PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack) {
        this.player = player;
        this.itemEntity = itemEntity;
        this.stack = stack;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge itemEntity() {
        return itemEntity;
    }

    public ItemSnapshot stack() {
        return stack;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
