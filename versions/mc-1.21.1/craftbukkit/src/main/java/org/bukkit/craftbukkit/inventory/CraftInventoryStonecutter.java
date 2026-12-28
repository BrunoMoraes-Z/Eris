// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.StonecutterSlots;
import org.bukkit.inventory.InventoryHolder;

/** The facade's inventory of this station (ADR-070). */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftInventoryStonecutter extends CraftResultInventory implements StonecutterSlots {

    public CraftInventoryStonecutter(
            ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
