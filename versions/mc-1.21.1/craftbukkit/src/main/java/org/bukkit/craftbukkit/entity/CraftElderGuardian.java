// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisElderGuardian;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ElderGuardian;

/** The facade wrapper of an {@code ElderGuardian} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftElderGuardian extends CraftElderGuardianBase {

    public CraftElderGuardian(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisElderGuardian(server, bridge));
    }

    @Override
    protected final ElderGuardian elderGuardianDelegate() {
        return (ElderGuardian) livingDelegate();
    }
}
