// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player tossed a stack into the world (the drop key, a click outside a container, or a death is
 * not included), fired on the main thread. NeoForge: {@code ItemTossEvent}; cancelling returns the
 * stack to the player as NeoForge does.
 */
public final class ItemDrop {

    private final PlayerBridge player;
    private final EntityBridge itemEntity;
    private final ItemSnapshot stack;
    private boolean cancelled;

    public ItemDrop(PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack) {
        this.player = player;
        this.itemEntity = itemEntity;
        this.stack = stack;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The item entity that was spawned for the drop. */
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
