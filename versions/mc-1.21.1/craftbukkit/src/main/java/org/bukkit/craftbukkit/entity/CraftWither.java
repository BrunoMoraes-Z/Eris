// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisWither;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Wither;

/** The facade wrapper of the {@code Wither} (ADR-045). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftWither extends CraftWitherBase {

    public CraftWither(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisWither(server, bridge));
    }

    private CraftWither(CraftServer server, LivingEntityBridge bridge, ErisWither delegate) {
        super(server, bridge, delegate);
        this.mob = delegate;
    }

    private final ErisWither mob;

    @Override
    protected final Wither witherDelegate() {
        return mob;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.boss.wither.WitherBoss getHandle() {
        return (net.minecraft.world.entity.boss.wither.WitherBoss) super.getHandle();
    }
}
