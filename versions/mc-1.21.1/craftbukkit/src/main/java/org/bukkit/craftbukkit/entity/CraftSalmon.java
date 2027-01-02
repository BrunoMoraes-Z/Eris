// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisSalmon;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Salmon;

/** The facade wrapper of a {@code Salmon} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSalmon extends CraftSalmonBase {

    public CraftSalmon(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisSalmon(server, bridge));
    }

    @Override
    protected final Salmon salmonDelegate() {
        return (Salmon) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.Salmon getHandle() {
        return (net.minecraft.world.entity.animal.Salmon) super.getHandle();
    }
}
