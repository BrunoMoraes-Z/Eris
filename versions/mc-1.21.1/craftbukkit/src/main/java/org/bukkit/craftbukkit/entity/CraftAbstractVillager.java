// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.AbstractVillager;

/** The base of the villager and wandering trader wrappers (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftAbstractVillager extends CraftAbstractVillagerBase {

    protected CraftAbstractVillager(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final AbstractVillager traderDelegate() {
        return (AbstractVillager) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.npc.AbstractVillager getHandle() {
        return (net.minecraft.world.entity.npc.AbstractVillager) super.getHandle();
    }
}
