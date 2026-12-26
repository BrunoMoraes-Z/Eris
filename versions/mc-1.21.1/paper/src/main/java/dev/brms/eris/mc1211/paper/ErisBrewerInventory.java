// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.block.BrewingStand;
import org.bukkit.inventory.InventoryHolder;

/** The inventory of a BrewingStand without the CraftBukkit facade. */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
final class ErisBrewerInventory extends ErisInventory implements BrewerSlots {

    ErisBrewerInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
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
