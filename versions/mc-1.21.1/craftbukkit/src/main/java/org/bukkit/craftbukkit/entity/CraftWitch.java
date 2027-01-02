// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisWitch;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Witch;

/** The facade wrapper of a {@code Witch} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftWitch extends CraftWitchBase {

    public CraftWitch(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisWitch(server, bridge));
    }

    @Override
    protected final Witch witchDelegate() {
        return (Witch) livingDelegate();
    }
}
