// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisWanderingTrader;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.WanderingTrader;

/** The facade wrapper of a {@code WanderingTrader} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftWanderingTrader extends CraftWanderingTraderBase {

    public CraftWanderingTrader(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisWanderingTrader(server, bridge));
    }

    @Override
    protected final WanderingTrader wanderingTraderDelegate() {
        return (WanderingTrader) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.npc.WanderingTrader getHandle() {
        return (net.minecraft.world.entity.npc.WanderingTrader) super.getHandle();
    }
}
