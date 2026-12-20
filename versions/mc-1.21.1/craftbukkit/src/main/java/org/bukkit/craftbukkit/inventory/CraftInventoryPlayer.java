// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisPlayerInventory;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.world.entity.player.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** The facade's player inventory (N2): {@link #getInventory()} is the live game inventory. */
public class CraftInventoryPlayer extends ErisPlayerInventory {

    public CraftInventoryPlayer(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
    }

    /** The game inventory of the player; the player's object changes on respawn, so never cache. */
    public Inventory getInventory() {
        return (Inventory) bridge().nativeHandle();
    }
}
