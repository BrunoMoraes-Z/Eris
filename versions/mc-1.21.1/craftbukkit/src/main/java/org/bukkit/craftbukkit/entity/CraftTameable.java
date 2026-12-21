// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisTameable;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a Tameable (a wolf, a cat, a parrot, a horse). The members of {@code
 * Tameable} are inherited from the generated {@code CraftTameableBase}, which forwards to the
 * {@link ErisTameable} this entity owns (or to a more specific Eris shape object when a subclass
 * passes one); the chain is {@code ... > CraftAnimals > CraftTameable}, so {@code instanceof}
 * checks of plugins match the plain Eris object of the same entity (ADR-025 decision 3).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftTameable extends CraftTameableBase {

    public CraftTameable(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisTameable(server, bridge));
    }

    protected CraftTameable(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final org.bukkit.entity.Tameable tameableDelegate() {
        return (org.bukkit.entity.Tameable) livingDelegate();
    }
}
