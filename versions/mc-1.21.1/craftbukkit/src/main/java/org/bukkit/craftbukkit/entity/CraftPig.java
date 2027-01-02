// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisPig;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code Pig} (ADR-050), over {@link CraftAnimals}. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftPig extends CraftPigBase {

    public CraftPig(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisPig(server, bridge));
    }

    @Override
    protected final org.bukkit.entity.Pig pigDelegate() {
        return (org.bukkit.entity.Pig) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.Pig getHandle() {
        return (net.minecraft.world.entity.animal.Pig) super.getHandle();
    }
}
