// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisEnderPearl;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.EnderPearl;

/** The facade wrapper of a {@code EnderPearl}. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftEnderPearl extends CraftEnderPearlBase {

    public CraftEnderPearl(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisEnderPearl(server, bridge));
    }

    private CraftEnderPearl(CraftServer server, EntityBridge bridge, ErisEnderPearl delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisEnderPearl typed;

    @Override
    protected final EnderPearl projectileDelegate() {
        return typed;
    }
}
