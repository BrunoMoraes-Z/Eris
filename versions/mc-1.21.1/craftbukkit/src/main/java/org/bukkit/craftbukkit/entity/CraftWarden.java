// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisWarden;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Warden;

/** The facade wrapper of a {@code Warden} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftWarden extends CraftWardenBase {

    public CraftWarden(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisWarden(server, bridge));
    }

    @Override
    protected final Warden wardenDelegate() {
        return (Warden) livingDelegate();
    }
}
