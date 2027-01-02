// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisBat;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Bat;

/** The facade wrapper of a {@code Bat} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftBat extends CraftBatBase {

    public CraftBat(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisBat(server, bridge));
    }

    @Override
    protected final Bat batDelegate() {
        return (Bat) livingDelegate();
    }
}
