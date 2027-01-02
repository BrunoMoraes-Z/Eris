// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisAbstractHorse;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.AbstractHorse;

/** The facade wrapper of an {@code AbstractHorse} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftAbstractHorse extends CraftAbstractHorseBase {

    public CraftAbstractHorse(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisAbstractHorse(server, bridge));
    }

    protected CraftAbstractHorse(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final AbstractHorse abstractHorseDelegate() {
        return (AbstractHorse) livingDelegate();
    }
}
