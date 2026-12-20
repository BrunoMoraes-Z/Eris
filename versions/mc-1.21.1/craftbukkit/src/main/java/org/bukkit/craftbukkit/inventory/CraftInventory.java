// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisInventory;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.world.Container;
import org.bukkit.inventory.InventoryHolder;

/** The facade's inventory (N2): {@link #getInventory()} is the live game container. */
public class CraftInventory extends ErisInventory {

    public CraftInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }

    /** The game container behind this inventory; read on each call, never cached. */
    public Container getInventory() {
        return (Container) bridge().nativeHandle();
    }
}
