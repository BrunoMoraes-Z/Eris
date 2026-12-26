// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisMinecart;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Minecart;

/** The facade wrapper of a minecart without a subtype of its own (ADR-057 section 8). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftMinecart extends CraftMinecartBase {

    private final ErisMinecart cart;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftMinecart(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.cart = new ErisMinecart(server, bridge);
        cart.adoptedBy(this);
    }

    @Override
    protected final Minecart cartDelegate() {
        return cart;
    }
}
