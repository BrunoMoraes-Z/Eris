// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisSnowball;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Snowball;

/** The facade wrapper of a {@code Snowball}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSnowball extends CraftSnowballBase {

    public CraftSnowball(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisSnowball(server, bridge));
    }

    private CraftSnowball(CraftServer server, EntityBridge bridge, ErisSnowball delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisSnowball typed;

    @Override
    protected final Snowball typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.Snowball getHandle() {
        return (net.minecraft.world.entity.projectile.Snowball) super.getHandle();
    }
}
