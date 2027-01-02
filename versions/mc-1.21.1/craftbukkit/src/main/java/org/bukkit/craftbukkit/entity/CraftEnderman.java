// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisEnderman;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Enderman;

/** The facade wrapper of the {@code Enderman} (ADR-045). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEnderman extends CraftEndermanBase {

    public CraftEnderman(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisEnderman(server, bridge));
    }

    private CraftEnderman(CraftServer server, LivingEntityBridge bridge, ErisEnderman delegate) {
        super(server, bridge, delegate);
        this.mob = delegate;
    }

    private final ErisEnderman mob;

    @Override
    protected final Enderman endermanDelegate() {
        return mob;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.monster.EnderMan getHandle() {
        return (net.minecraft.world.entity.monster.EnderMan) super.getHandle();
    }
}
