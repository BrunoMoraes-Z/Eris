// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Location;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryHolder;

/**
 * The holder of an inventory whose Bukkit holder, type and location are not those its bridge
 * reports: the ends of an automatic transfer (ADR-039) and a container block's state. {@link
 * ErisInventory} answers from this instead. The Bukkit holder is built on the first request.
 */
interface ContainerHolder extends InventoryHolder {

    /** What {@code Inventory#getHolder} answers. */
    InventoryHolder resolve();

    InventoryType type();

    Location location();
}
