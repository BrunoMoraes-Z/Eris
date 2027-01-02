// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisSpectralArrow;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.SpectralArrow;

/** The facade wrapper of a {@code SpectralArrow}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSpectralArrow extends CraftSpectralArrowBase {

    public CraftSpectralArrow(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisSpectralArrow(server, bridge));
    }

    private CraftSpectralArrow(
            CraftServer server, EntityBridge bridge, ErisSpectralArrow delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisSpectralArrow typed;

    @Override
    protected final SpectralArrow typedDelegate() {
        return typed;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.SpectralArrow getHandle() {
        return (net.minecraft.world.entity.projectile.SpectralArrow) super.getHandle();
    }
}
