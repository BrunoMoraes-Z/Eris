// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A hopper or hopper minecart is about to take an item entity from the world, fired on the main
 * thread before the item is touched (ADR-039; Bukkit {@code InventoryPickupItemEvent}). A cancel
 * leaves the item entity where it is and the hopper tries the next one.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class InventoryPickup {

    private final ItemEndpoint inventory;
    private final EntityBridge item;
    private boolean cancelled;

    public InventoryPickup(ItemEndpoint inventory, EntityBridge item) {
        this.inventory = inventory;
        this.item = item;
    }

    /** The hopper or hopper minecart. */
    public ItemEndpoint inventory() {
        return inventory;
    }

    /** The item entity. */
    public EntityBridge item() {
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
