// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisLargeFireball;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code LargeFireball}: the members beyond {@code Projectile} forward. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftLargeFireball extends CraftLargeFireballBase {

    public CraftLargeFireball(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisLargeFireball(server, bridge));
    }

    private CraftLargeFireball(
            CraftServer server, EntityBridge bridge, ErisLargeFireball delegate) {
        super(server, bridge, delegate);
        this.fireball = delegate;
    }

    private final ErisLargeFireball fireball;

    @Override
    protected final org.bukkit.entity.LargeFireball fireballDelegate() {
        return fireball;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.LargeFireball getHandle() {
        return (net.minecraft.world.entity.projectile.LargeFireball) super.getHandle();
    }
}
