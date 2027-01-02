// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.LlamaSlots;
import org.bukkit.inventory.InventoryHolder;

/**
 * The inventory of a horse (ADR-071 W2). The bridge's view resolves the horse's container on every
 * call (ADR-057 section 8), so nothing is kept here.
 */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftLlamaInventory extends CraftInventory implements LlamaSlots {

    public CraftLlamaInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
