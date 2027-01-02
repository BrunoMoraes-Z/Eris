// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisThrownExpBottle;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ThrownExpBottle;

/** The facade wrapper of a {@code ThrownExpBottle}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftThrownExpBottle extends CraftThrownExpBottleBase {

    public CraftThrownExpBottle(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisThrownExpBottle(server, bridge));
    }

    private CraftThrownExpBottle(
            CraftServer server, EntityBridge bridge, ErisThrownExpBottle delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisThrownExpBottle typed;

    @Override
    protected final ThrownExpBottle typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.ThrownExperienceBottle getHandle() {
        return (net.minecraft.world.entity.projectile.ThrownExperienceBottle) super.getHandle();
    }
}
