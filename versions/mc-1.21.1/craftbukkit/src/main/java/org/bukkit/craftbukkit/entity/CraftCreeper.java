// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisCreeper;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code Creeper} (ADR-050), over {@link CraftMonster}. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftCreeper extends CraftCreeperBase {

    public CraftCreeper(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisCreeper(server, bridge));
    }

    @Override
    protected final org.bukkit.entity.Creeper creeperDelegate() {
        return (org.bukkit.entity.Creeper) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.monster.Creeper getHandle() {
        return (net.minecraft.world.entity.monster.Creeper) super.getHandle();
    }
}
