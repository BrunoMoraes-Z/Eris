// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisTropicalFish;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.TropicalFish;

/** The facade wrapper of a {@code TropicalFish} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftTropicalFish extends CraftTropicalFishBase {

    public CraftTropicalFish(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisTropicalFish(server, bridge));
    }

    @Override
    protected final TropicalFish tropicalFishDelegate() {
        return (TropicalFish) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.TropicalFish getHandle() {
        return (net.minecraft.world.entity.animal.TropicalFish) super.getHandle();
    }
}
