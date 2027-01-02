// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisIllusioner;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Illusioner;

/** The facade wrapper of an {@code Illusioner} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftIllusioner extends CraftIllusionerBase {

    public CraftIllusioner(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisIllusioner(server, bridge));
    }

    @Override
    protected final Illusioner illusionerDelegate() {
        return (Illusioner) livingDelegate();
    }
}
