// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.FurnaceSlots;
import org.bukkit.block.Furnace;
import org.bukkit.inventory.InventoryHolder;

/** The facade's inventory of a Furnace (ADR-063). */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftInventoryFurnace extends CraftInventory implements FurnaceSlots {

    public CraftInventoryFurnace(
            ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }

    @Override
    public Furnace getHolder() {
        return super.getHolder() instanceof Furnace found ? found : null;
    }

    @Override
    public Furnace getHolder(boolean useSnapshot) {
        return super.getHolder(useSnapshot) instanceof Furnace found ? found : null;
    }
}
