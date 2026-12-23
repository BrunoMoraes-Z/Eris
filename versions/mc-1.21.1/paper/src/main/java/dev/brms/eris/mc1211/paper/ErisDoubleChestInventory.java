// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.Location;
import org.bukkit.block.DoubleChest;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

/** Both halves of a double chest (ADR-039), the inventory behind a {@link DoubleChest} holder. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public class ErisDoubleChestInventory extends ErisInventory implements DoubleChestInventory {

    private final Inventory left;
    private final Inventory right;

    public ErisDoubleChestInventory(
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
        return between(left, right);
    }

    /** Paper's location of a double chest: between the two blocks. */
    public static Location between(Inventory left, Inventory right) {
        return left.getLocation().add(right.getLocation()).multiply(0.5);
    }
}
