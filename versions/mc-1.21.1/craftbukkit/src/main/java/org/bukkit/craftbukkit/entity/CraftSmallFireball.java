// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisSmallFireball;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code SmallFireball}: the members beyond {@code Projectile} forward. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftSmallFireball extends CraftSmallFireballBase {

    public CraftSmallFireball(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisSmallFireball(server, bridge));
    }

    private CraftSmallFireball(
            CraftServer server, EntityBridge bridge, ErisSmallFireball delegate) {
        super(server, bridge, delegate);
        this.fireball = delegate;
    }

    private final ErisSmallFireball fireball;

    @Override
    protected final org.bukkit.entity.SmallFireball fireballDelegate() {
        return fireball;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.SmallFireball getHandle() {
        return (net.minecraft.world.entity.projectile.SmallFireball) super.getHandle();
    }
}
