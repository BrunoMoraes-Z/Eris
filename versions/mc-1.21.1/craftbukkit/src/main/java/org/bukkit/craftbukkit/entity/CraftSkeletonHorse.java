// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisSkeletonHorse;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.SkeletonHorse;

/** The facade wrapper of a {@code SkeletonHorse} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftSkeletonHorse extends CraftSkeletonHorseBase {

    public CraftSkeletonHorse(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisSkeletonHorse(server, bridge));
    }

    @Override
    protected final SkeletonHorse skeletonHorseDelegate() {
        return (SkeletonHorse) livingDelegate();
    }
}
