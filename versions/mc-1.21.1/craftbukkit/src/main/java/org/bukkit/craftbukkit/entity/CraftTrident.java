// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisTrident;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Trident;

/** The facade wrapper of a {@code Trident}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftTrident extends CraftTridentBase {

    public CraftTrident(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisTrident(server, bridge));
    }

    private CraftTrident(CraftServer server, EntityBridge bridge, ErisTrident delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisTrident typed;

    @Override
    protected final Trident typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.ThrownTrident getHandle() {
        return (net.minecraft.world.entity.projectile.ThrownTrident) super.getHandle();
    }
}
