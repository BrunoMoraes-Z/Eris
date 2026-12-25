// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.ErisContainerCart;
import dev.brms.eris.mc1211.paper.ErisHopperMinecart;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.minecart.HopperMinecart;

/** The facade wrapper of a container minecart (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftMinecartHopper extends CraftMinecartHopperBase implements ErisContainerCart {

    private final ErisHopperMinecart cart;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftMinecartHopper(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.cart = new ErisHopperMinecart(server, bridge);
        cart.adoptedBy(this);
    }

    @Override
    protected final HopperMinecart cartDelegate() {
        return cart;
    }

    @Override
    public void container(InventoryBridge container, int entityId) {
        cart.container(container, entityId);
    }

    @Override
    public org.bukkit.loot.LootTable getLootTable() {
        return CartLoot.table(this);
    }

    @Override
    public long getSeed() {
        return CartLoot.seed(this);
    }

    @Override
    public void setLootTable(org.bukkit.loot.LootTable table) {
        CartLoot.set(this, table, getSeed());
    }

    @Override
    public void setLootTable(org.bukkit.loot.LootTable table, long seed) {
        CartLoot.set(this, table, seed);
    }

    @Override
    public void setSeed(long seed) {
        CartLoot.set(this, getLootTable(), seed);
    }
}
