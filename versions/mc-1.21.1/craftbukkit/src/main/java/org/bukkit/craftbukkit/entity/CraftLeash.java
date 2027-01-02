// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisLeashHitch;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.LeashHitch;

/** The facade wrapper of a leash knot, under Paper's class name (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftLeash extends CraftHanging implements LeashHitch {

    public CraftLeash(CraftServer server, EntityBridge bridge) {
        super(server, bridge, new ErisLeashHitch(server, bridge));
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.decoration.LeashFenceKnotEntity getHandle() {
        return (net.minecraft.world.entity.decoration.LeashFenceKnotEntity) super.getHandle();
    }
}
