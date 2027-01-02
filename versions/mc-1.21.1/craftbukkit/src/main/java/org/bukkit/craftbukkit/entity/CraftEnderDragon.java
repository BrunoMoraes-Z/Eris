// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisEnderDragon;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.EnderDragon;

/** The facade wrapper of an {@code EnderDragon} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEnderDragon extends CraftEnderDragonBase {

    public CraftEnderDragon(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisEnderDragon(server, bridge));
    }

    @Override
    protected final EnderDragon enderDragonDelegate() {
        return (EnderDragon) livingDelegate();
    }
}
