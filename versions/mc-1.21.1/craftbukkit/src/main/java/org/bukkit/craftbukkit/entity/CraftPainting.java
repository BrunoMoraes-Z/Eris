// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisPainting;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Painting;

/** The facade wrapper of a painting (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftPainting extends CraftPaintingBase {

    public CraftPainting(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisPainting(server, bridge));
    }

    protected CraftPainting(CraftServer server, EntityBridge bridge, ErisPainting delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisPainting typed;

    @Override
    protected final Painting paintingDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.decoration.Painting getHandle() {
        return (net.minecraft.world.entity.decoration.Painting) super.getHandle();
    }
}
