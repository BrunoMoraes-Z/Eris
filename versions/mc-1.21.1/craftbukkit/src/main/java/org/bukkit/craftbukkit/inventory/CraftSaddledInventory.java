// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.SaddledSlots;
import org.bukkit.inventory.InventoryHolder;

/**
 * The inventory of a donkey, mule, camel, skeleton or zombie horse (ADR-071 W2). The bridge's view
 * resolves the horse's container on every call (ADR-057 section 8), so nothing is kept here.
 */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftSaddledInventory extends CraftInventory implements SaddledSlots {

    public CraftSaddledInventory(
            ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
