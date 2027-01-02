// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisPiglin;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Piglin;

/** The facade wrapper of a {@code Piglin} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftPiglin extends CraftPiglinBase {

    public CraftPiglin(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisPiglin(server, bridge));
    }

    @Override
    protected final Piglin piglinDelegate() {
        return (Piglin) livingDelegate();
    }
}
