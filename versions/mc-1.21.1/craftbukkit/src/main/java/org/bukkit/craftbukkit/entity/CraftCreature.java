// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisCreature;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a Creature that is neither an animal nor a monster (a villager). The
 * members of {@code Creature} are inherited from the generated {@code CraftCreatureBase}, which
 * forwards to the {@link ErisCreature} this entity owns (or to a more specific Eris shape object
 * when a subclass passes one); the chain is {@code ... > CraftMob > CraftCreature}, so {@code
 * instanceof} checks of plugins match the plain Eris object of the same entity (ADR-025 decision
 * 3).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftCreature extends CraftCreatureBase {

    public CraftCreature(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisCreature(server, bridge));
    }

    protected CraftCreature(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final org.bukkit.entity.Creature creatureDelegate() {
        return (org.bukkit.entity.Creature) livingDelegate();
    }
}
