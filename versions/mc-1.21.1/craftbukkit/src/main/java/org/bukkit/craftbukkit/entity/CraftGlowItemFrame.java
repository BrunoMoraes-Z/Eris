// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisGlowItemFrame;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.GlowItemFrame;

/** The facade wrapper of a glow item frame (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftGlowItemFrame extends CraftItemFrame implements GlowItemFrame {

    public CraftGlowItemFrame(CraftServer server, EntityBridge bridge) {
        super(server, bridge, new ErisGlowItemFrame(server, bridge));
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.decoration.GlowItemFrame getHandle() {
        return (net.minecraft.world.entity.decoration.GlowItemFrame) super.getHandle();
    }
}
