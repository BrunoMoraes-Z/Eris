// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisContainerCart;
import dev.brms.eris.mc1211.paper.ErisStorageMinecart;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.minecart.StorageMinecart;

/** The facade wrapper of a container minecart (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftMinecartChest extends CraftMinecartChestBase implements ErisContainerCart {

    private final ErisStorageMinecart cart;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftMinecartChest(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.cart = new ErisStorageMinecart(server, bridge);
        cart.adoptedBy(this);
    }

    @Override
    protected final StorageMinecart cartDelegate() {
        return cart;
    }

    @Override
    public void container(InventoryBridge container, int entityId) {
        cart.container(container, entityId);
    }
}
