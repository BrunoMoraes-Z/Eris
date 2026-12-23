// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisDoubleChestInventory;
import dev.brms.eris.mc1211.paper.ErisServer;
import org.bukkit.Location;
import org.bukkit.block.DoubleChest;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

/** Both halves of a double chest under Paper's class name (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftInventoryDoubleChest extends CraftInventory implements DoubleChestInventory {

    private final Inventory left;
    private final Inventory right;

    public CraftInventoryDoubleChest(
            ErisServer server, InventoryBridge both, Inventory left, Inventory right) {
        super(server, both, null);
        this.left = left;
        this.right = right;
    }

    @Override
    public Inventory getLeftSide() {
        return left;
    }

    @Override
    public Inventory getRightSide() {
        return right;
    }

    @Override
    public DoubleChest getHolder() {
        return new DoubleChest(this);
    }

    @Override
    public DoubleChest getHolder(boolean useSnapshot) {
        return getHolder();
    }

    @Override
    public Location getLocation() {
        return ErisDoubleChestInventory.between(left, right);
    }
}
