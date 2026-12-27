// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.block.Furnace;
import org.bukkit.inventory.InventoryHolder;

/** The inventory of a Furnace without the CraftBukkit facade. */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
final class ErisFurnaceInventory extends ErisInventory implements FurnaceSlots {

    ErisFurnaceInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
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
