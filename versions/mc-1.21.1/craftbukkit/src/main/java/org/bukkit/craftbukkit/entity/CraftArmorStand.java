// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisArmorStand;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ArmorStand;

/** The facade wrapper of an armor stand (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftArmorStand extends CraftArmorStandBase {

    public CraftArmorStand(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisArmorStand(server, bridge));
    }

    private CraftArmorStand(
            CraftServer server, LivingEntityBridge bridge, ErisArmorStand delegate) {
        super(server, bridge, delegate);
        this.stand = delegate;
    }

    private final ErisArmorStand stand;

    @Override
    protected final ArmorStand standDelegate() {
        return stand;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.decoration.ArmorStand getHandle() {
        return (net.minecraft.world.entity.decoration.ArmorStand) super.getHandle();
    }
}
