// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisTadpole;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Tadpole;

/** The facade wrapper of a {@code Tadpole} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftTadpole extends CraftTadpoleBase {

    public CraftTadpole(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisTadpole(server, bridge));
    }

    @Override
    protected final Tadpole tadpoleDelegate() {
        return (Tadpole) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.frog.Tadpole getHandle() {
        return (net.minecraft.world.entity.animal.frog.Tadpole) super.getHandle();
    }
}
