// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisMagmaCube;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.MagmaCube;

/** The facade wrapper of a {@code MagmaCube} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftMagmaCube extends CraftMagmaCubeBase {

    public CraftMagmaCube(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisMagmaCube(server, bridge));
    }

    @Override
    protected final MagmaCube magmaCubeDelegate() {
        return (MagmaCube) livingDelegate();
    }
}
