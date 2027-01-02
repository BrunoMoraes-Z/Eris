// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisFirework;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Firework;

/** The facade wrapper of a {@code Firework}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftFirework extends CraftFireworkBase {

    public CraftFirework(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisFirework(server, bridge));
    }

    private CraftFirework(CraftServer server, EntityBridge bridge, ErisFirework delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisFirework typed;

    @Override
    protected final Firework typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.FireworkRocketEntity getHandle() {
        return (net.minecraft.world.entity.projectile.FireworkRocketEntity) super.getHandle();
    }
}
