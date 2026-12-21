// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisMonster;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a Monster (a zombie, a creeper). The members of {@code Monster} are
 * inherited from the generated {@code CraftMonsterBase}, which forwards to the {@link ErisMonster}
 * this entity owns (or to a more specific Eris shape object when a subclass passes one); the chain
 * is {@code ... > CraftCreature > CraftMonster}, so {@code instanceof} checks of plugins match the
 * plain Eris object of the same entity (ADR-025 decision 3).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftMonster extends CraftMonsterBase {

    public CraftMonster(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisMonster(server, bridge));
    }

    protected CraftMonster(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final org.bukkit.entity.Monster monsterDelegate() {
        return (org.bukkit.entity.Monster) livingDelegate();
    }
}
