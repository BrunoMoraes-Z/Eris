// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisSnowman;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Snowman;

/** The facade wrapper of the {@code Snowman} (ADR-045). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSnowman extends CraftSnowmanBase {

    public CraftSnowman(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisSnowman(server, bridge));
    }

    private CraftSnowman(CraftServer server, LivingEntityBridge bridge, ErisSnowman delegate) {
        super(server, bridge, delegate);
        this.mob = delegate;
    }

    private final ErisSnowman mob;

    @Override
    protected final Snowman snowmanDelegate() {
        return mob;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.animal.SnowGolem getHandle() {
        return (net.minecraft.world.entity.animal.SnowGolem) super.getHandle();
    }
}
