// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisArrow;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Arrow;

/** The facade wrapper of a {@code Arrow}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftArrow extends CraftArrowBase {

    public CraftArrow(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisArrow(server, bridge));
    }

    private CraftArrow(CraftServer server, EntityBridge bridge, ErisArrow delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisArrow typed;

    @Override
    protected final Arrow typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.Arrow getHandle() {
        return (net.minecraft.world.entity.projectile.Arrow) super.getHandle();
    }
}
