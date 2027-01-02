// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisTntPrimed;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.TNTPrimed;

/** The facade wrapper of primed TNT, under Paper's class name. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftTNTPrimed extends CraftTNTPrimedBase {

    private final ErisTntPrimed tnt;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftTNTPrimed(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.tnt = new ErisTntPrimed(server, bridge);
        tnt.adoptedBy(this);
    }

    @Override
    protected final TNTPrimed tntDelegate() {
        return tnt;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.item.PrimedTnt getHandle() {
        return (net.minecraft.world.entity.item.PrimedTnt) super.getHandle();
    }
}
