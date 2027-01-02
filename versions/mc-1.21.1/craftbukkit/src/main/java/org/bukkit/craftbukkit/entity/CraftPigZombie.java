// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisPigZombie;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code PigZombie} (ADR-050), over {@link CraftAgeableMonster}. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftPigZombie extends CraftPigZombieBase {

    public CraftPigZombie(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisPigZombie(server, bridge));
    }

    @Override
    protected final org.bukkit.entity.PigZombie pigZombieDelegate() {
        return (org.bukkit.entity.PigZombie) livingDelegate();
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.monster.ZombifiedPiglin getHandle() {
        return (net.minecraft.world.entity.monster.ZombifiedPiglin) super.getHandle();
    }
}
