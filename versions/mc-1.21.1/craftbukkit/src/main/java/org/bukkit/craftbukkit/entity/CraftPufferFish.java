// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisPufferFish;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.PufferFish;

/** The facade wrapper of a {@code PufferFish} (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftPufferFish extends CraftPufferFishBase {

    public CraftPufferFish(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisPufferFish(server, bridge));
    }

    @Override
    protected final PufferFish pufferFishDelegate() {
        return (PufferFish) livingDelegate();
    }
}
