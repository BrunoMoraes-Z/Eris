// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Fish;

/** The base of the fish wrappers, as Paper (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftFish extends CraftFishBase {

    protected CraftFish(CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final Fish fishDelegate() {
        return (Fish) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.AbstractFish getHandle() {
        return (net.minecraft.world.entity.animal.AbstractFish) super.getHandle();
    }
}
