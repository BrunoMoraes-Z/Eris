// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisShulker;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Shulker;

/** The facade wrapper of a {@code Shulker} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftShulker extends CraftShulkerBase {

    public CraftShulker(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisShulker(server, bridge));
    }

    @Override
    protected final Shulker shulkerDelegate() {
        return (Shulker) livingDelegate();
    }
}
