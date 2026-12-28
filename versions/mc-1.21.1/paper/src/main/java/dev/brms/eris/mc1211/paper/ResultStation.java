// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.inventory.Inventory;

/**
 * A station whose result is its last slot, in a container of its own. As Paper's {@code
 * CraftResultInventory}, the contents, the searches and {@code addItem} cover the inputs only,
 * while the size, the indexed access and {@code clear} include the result.
 */
public interface ResultStation extends Inventory {}
