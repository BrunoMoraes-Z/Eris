// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisVillager;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Villager;

/** The facade wrapper of a {@code Villager} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftVillager extends CraftVillagerBase {

    public CraftVillager(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisVillager(server, bridge));
    }

    @Override
    protected final Villager villagerDelegate() {
        return (Villager) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.npc.Villager getHandle() {
        return (net.minecraft.world.entity.npc.Villager) super.getHandle();
    }
}
