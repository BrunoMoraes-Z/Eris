// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisMob;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a living entity that is a Bukkit Mob but not a Creature (a slime, a ghast).
 * The members of {@code Mob} are inherited from the generated {@code CraftMobBase}, which forwards
 * to the {@link ErisMob} this entity owns (or to a more specific Eris shape object when a subclass
 * passes one); the chain is {@code CraftEntity > CraftLivingEntity > CraftMob}, so {@code
 * instanceof} checks of plugins match the plain Eris object of the same entity (ADR-025 decision
 * 3).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftMob extends CraftMobBase {

    public CraftMob(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisMob(server, bridge));
    }

    protected CraftMob(CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final org.bukkit.entity.Mob mobDelegate() {
        return (org.bukkit.entity.Mob) livingDelegate();
    }
}
