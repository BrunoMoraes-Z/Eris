// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisCod;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Cod;

/** The facade wrapper of a {@code Cod} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftCod extends CraftCodBase {

    public CraftCod(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisCod(server, bridge));
    }

    @Override
    protected final Cod codDelegate() {
        return (Cod) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.Cod getHandle() {
        return (net.minecraft.world.entity.animal.Cod) super.getHandle();
    }
}
