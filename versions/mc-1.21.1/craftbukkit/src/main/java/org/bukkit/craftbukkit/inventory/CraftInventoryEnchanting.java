// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.EnchantingSlots;
import dev.brms.eris.mc1211.paper.ErisServer;
import org.bukkit.inventory.InventoryHolder;

/** The facade's inventory of this station (ADR-070). */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftInventoryEnchanting extends CraftInventory implements EnchantingSlots {

    public CraftInventoryEnchanting(
            ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
