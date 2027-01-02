// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisEgg;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Egg;

/** The facade wrapper of a thrown egg (ADR-062). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEgg extends CraftEggBase {

    public CraftEgg(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisEgg(server, bridge));
    }

    protected CraftEgg(CraftServer server, EntityBridge bridge, ErisEgg delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisEgg typed;

    @Override
    protected final Egg eggDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.ThrownEgg getHandle() {
        return (net.minecraft.world.entity.projectile.ThrownEgg) super.getHandle();
    }
}
