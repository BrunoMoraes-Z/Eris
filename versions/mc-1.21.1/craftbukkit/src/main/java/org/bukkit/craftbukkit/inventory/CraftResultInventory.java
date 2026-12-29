// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ResultStation;
import org.bukkit.inventory.InventoryHolder;

/** The facade's base of the stations with a separate result (ADR-070). */
public class CraftResultInventory extends CraftInventory implements ResultStation {

    public CraftResultInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
