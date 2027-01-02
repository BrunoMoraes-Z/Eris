// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisAreaEffectCloud;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.AreaEffectCloud;

/** The facade wrapper of an {@code AreaEffectCloud} (ADR-065). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftAreaEffectCloud extends CraftAreaEffectCloudBase {

    private final ErisAreaEffectCloud cloud;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftAreaEffectCloud(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.cloud = new ErisAreaEffectCloud(server, bridge);
        cloud.adoptedBy(this);
    }

    @Override
    protected final AreaEffectCloud cloudDelegate() {
        return cloud;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.AreaEffectCloud getHandle() {
        return (net.minecraft.world.entity.AreaEffectCloud) super.getHandle();
    }
}
