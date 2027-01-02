// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisThrownPotion;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ThrownPotion;

/** The facade wrapper of a {@code ThrownPotion}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftThrownPotion extends CraftThrownPotionBase {

    public CraftThrownPotion(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisThrownPotion(server, bridge));
    }

    private CraftThrownPotion(CraftServer server, EntityBridge bridge, ErisThrownPotion delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisThrownPotion typed;

    @Override
    protected final ThrownPotion typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.ThrownPotion getHandle() {
        return (net.minecraft.world.entity.projectile.ThrownPotion) super.getHandle();
    }
}
