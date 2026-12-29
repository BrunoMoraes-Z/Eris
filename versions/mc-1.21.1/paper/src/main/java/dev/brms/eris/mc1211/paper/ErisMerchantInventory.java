// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.inventory.InventoryHolder;

/** The inventory of this station without the CraftBukkit facade. */
@SuppressWarnings({"cast", "deprecation", "removal", "unchecked"})
final class ErisMerchantInventory extends ErisInventory implements MerchantSlots {

    ErisMerchantInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }
}
