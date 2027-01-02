// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisRaider;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Raider;

/** The facade wrapper of a {@code Raider} (ADR-070 track R). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftRaider extends CraftRaiderBase {

    public CraftRaider(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisRaider(server, bridge));
    }

    protected CraftRaider(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    @Override
    protected final Raider raiderDelegate() {
        return (Raider) livingDelegate();
    }
}
