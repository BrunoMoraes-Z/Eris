// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisItemFrame;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ItemFrame;

/** The facade wrapper of an item frame (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftItemFrame extends CraftItemFrameBase {

    public CraftItemFrame(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisItemFrame(server, bridge));
    }

    protected CraftItemFrame(CraftServer server, EntityBridge bridge, ErisItemFrame delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisItemFrame typed;

    @Override
    protected final ItemFrame frameDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.decoration.ItemFrame getHandle() {
        return (net.minecraft.world.entity.decoration.ItemFrame) super.getHandle();
    }
}
