// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.BrewerSlots;
import dev.brms.eris.mc1211.paper.ErisServer;
import org.bukkit.block.BrewingStand;
import org.bukkit.inventory.InventoryHolder;

/** The facade's inventory of a BrewingStand (ADR-063). */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
public class CraftInventoryBrewer extends CraftInventory implements BrewerSlots {

    public CraftInventoryBrewer(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }

    @Override
    public BrewingStand getHolder() {
        return super.getHolder() instanceof BrewingStand found ? found : null;
    }

    @Override
    public BrewingStand getHolder(boolean useSnapshot) {
        return super.getHolder(useSnapshot) instanceof BrewingStand found ? found : null;
    }
}
