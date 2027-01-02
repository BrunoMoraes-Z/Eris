// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisEnderCrystal;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.EnderCrystal;

/** The facade wrapper of an end crystal (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEnderCrystal extends CraftEnderCrystalBase {

    private final ErisEnderCrystal crystal;

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    public CraftEnderCrystal(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.crystal = new ErisEnderCrystal(server, bridge);
        crystal.adoptedBy(this);
    }

    @Override
    protected final EnderCrystal crystalDelegate() {
        return crystal;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.boss.enderdragon.EndCrystal getHandle() {
        return (net.minecraft.world.entity.boss.enderdragon.EndCrystal) super.getHandle();
    }
}
