// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisSlime;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Slime;

/** The facade wrapper of a {@code Slime} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSlime extends CraftSlimeBase {

    public CraftSlime(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisSlime(server, bridge));
    }

    protected CraftSlime(CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final Slime slimeDelegate() {
        return (Slime) livingDelegate();
    }
}
