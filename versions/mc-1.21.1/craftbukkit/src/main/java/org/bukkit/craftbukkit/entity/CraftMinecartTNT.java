// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisExplosiveMinecart;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.minecart.ExplosiveMinecart;

/** The facade wrapper of a TNT minecart. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftMinecartTNT extends CraftMinecartTNTBase {

    private final ErisExplosiveMinecart cart;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftMinecartTNT(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.cart = new ErisExplosiveMinecart(server, bridge);
        cart.adoptedBy(this);
    }

    @Override
    protected final ExplosiveMinecart cartDelegate() {
        return cart;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.vehicle.MinecartTNT getHandle() {
        return (net.minecraft.world.entity.vehicle.MinecartTNT) super.getHandle();
    }
}
