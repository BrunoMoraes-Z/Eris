// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player tossed a stack into the world (the drop key, a click outside a container, or a death is
 * not included), fired on the main thread. NeoForge: {@code ItemTossEvent}; cancelling returns the
 * stack to the player as NeoForge does.
 */
public final class ItemDrop implements Vetoable {

    private final PlayerBridge player;
    private final EntityBridge itemEntity;
    private final ItemSnapshot stack;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public ItemDrop(
            PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack, boolean vetoed) {
        this.player = player;
        this.itemEntity = itemEntity;
        this.stack = stack;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public ItemDrop(PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack) {
        this(player, itemEntity, stack, false);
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

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
