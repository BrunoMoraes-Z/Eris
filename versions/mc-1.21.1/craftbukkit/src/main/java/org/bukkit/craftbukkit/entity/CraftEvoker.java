// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisEvoker;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Evoker;

/** The facade wrapper of an {@code Evoker} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEvoker extends CraftEvokerBase {

    public CraftEvoker(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisEvoker(server, bridge));
    }

    @Override
    protected final Evoker evokerDelegate() {
        return (Evoker) livingDelegate();
    }
}
