// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisHanging;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Hanging;

/** The facade wrapper of a block-attached entity (ADR-039). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftHanging extends CraftHangingBase {

    private final ErisHanging hanging;

    public CraftHanging(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisHanging(server, bridge));
    }

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    protected CraftHanging(CraftServer server, EntityBridge bridge, ErisHanging hanging) {
        super(server, bridge);
        this.hanging = hanging;
        hanging.adoptedBy(this);
    }

    @Override
    protected final Hanging hangingDelegate() {
        return hanging;
    }
}
