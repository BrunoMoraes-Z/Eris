// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisStrider;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Strider;

/** The facade wrapper of a {@code Strider} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftStrider extends CraftStriderBase {

    public CraftStrider(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisStrider(server, bridge));
    }

    @Override
    protected final Strider striderDelegate() {
        return (Strider) livingDelegate();
    }
}
