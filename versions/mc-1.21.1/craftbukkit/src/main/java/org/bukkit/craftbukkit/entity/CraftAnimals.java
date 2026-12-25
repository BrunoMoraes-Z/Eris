// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisAnimals;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of an Animals that is not tameable (a cow, a pig, a sheep). The members of
 * {@code Animals} are inherited from the generated {@code CraftAnimalsBase}, which forwards to the
 * {@link ErisAnimals} this entity owns (or to a more specific Eris shape object when a subclass
 * passes one); the chain is {@code ... > CraftCreature > CraftAnimals}, so {@code instanceof}
 * checks of plugins match the plain Eris object of the same entity (ADR-025 decision 3).
 *
 * <p>Age, baby and adult come from {@link CraftAgeable}, as in Paper's chain.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftAnimals extends CraftAnimalsBase {

    public CraftAnimals(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisAnimals(server, bridge));
    }

    protected CraftAnimals(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final org.bukkit.entity.Animals animalsDelegate() {
        return (org.bukkit.entity.Animals) livingDelegate();
    }
}
