// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.function.Supplier;

/**
 * A hopper, hopper minecart, dropper or crafter is about to move an item between two inventories,
 * fired on the main thread when the target has accepted the item and before it receives it
 * (ADR-039; Bukkit {@code InventoryMoveItemEvent}). A transfer that would fail anyway fires
 * nothing. A cancel ends the attempt: a hopper or dropper keeps the item and a hopper waits its
 * normal cooldown; a crafter, whose ingredients are spent, drops the item in the world, as on
 * Paper.
 *
 * <p>Mod pipes and machines that call item handlers directly do not come through here. Not {@link
 * Vetoable}: no NeoForge event exists. Hot path: the item is read lazily. Main-thread confined: a
 * handler must not retain the instance.
 */
public final class InventoryMove {

    private final ItemEndpoint source;
    private final ItemEndpoint destination;
    private final boolean sourceInitiated;
    private final Supplier<ItemSnapshot> itemReader;
    private ItemSnapshot item;
    private boolean cancelled;

    /**
     * @param sourceInitiated true for a push (the source moves the item), false for a pull
     * @param item gives the moved stack; called at most once, on the main thread, during the event
     */
    public InventoryMove(
            ItemEndpoint source,
            ItemEndpoint destination,
            boolean sourceInitiated,
            Supplier<ItemSnapshot> item) {
        this.source = source;
        this.destination = destination;
        this.sourceInitiated = sourceInitiated;
        this.itemReader = item;
    }

    public ItemEndpoint source() {
        return source;
    }

    public ItemEndpoint destination() {
        return destination;
    }

    public boolean sourceInitiated() {
        return sourceInitiated;
    }

    /** The end that moves the item. */
    public ItemEndpoint initiator() {
        return sourceInitiated ? source : destination;
    }

    /** The moved stack, read-only: replacing it is not supported (ADR-039). */
    public ItemSnapshot item() {
        if (item == null) {
            item = itemReader.get();
        }
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
