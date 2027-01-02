// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisSheep;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Sheep;

/** The facade wrapper of a {@code Sheep} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSheep extends CraftSheepBase {

    public CraftSheep(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisSheep(server, bridge));
    }

    @Override
    protected final Sheep sheepDelegate() {
        return (Sheep) livingDelegate();
    }
}
