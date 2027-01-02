// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisTurtle;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Turtle;

/** The facade wrapper of a {@code Turtle} (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftTurtle extends CraftTurtleBase {

    public CraftTurtle(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisTurtle(server, bridge));
    }

    @Override
    protected final Turtle turtleDelegate() {
        return (Turtle) livingDelegate();
    }
}
