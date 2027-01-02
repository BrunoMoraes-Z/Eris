// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisExperienceOrb;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ExperienceOrb;

/** The facade wrapper of an {@code ExperienceOrb} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftExperienceOrb extends CraftExperienceOrbBase {

    private final ErisExperienceOrb orb;

    public CraftExperienceOrb(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.orb = new ErisExperienceOrb(server, bridge);
    }

    @Override
    protected final ExperienceOrb orbDelegate() {
        return orb;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.ExperienceOrb getHandle() {
        return (net.minecraft.world.entity.ExperienceOrb) super.getHandle();
    }
}
