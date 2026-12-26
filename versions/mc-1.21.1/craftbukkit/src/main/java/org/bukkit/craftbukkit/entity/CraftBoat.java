// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisBoat;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Boat;

/** The facade wrapper of a boat (ADR-062). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftBoat extends CraftBoatBase {

    private final ErisBoat boat;

    public CraftBoat(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisBoat(server, bridge));
    }

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    protected CraftBoat(CraftServer server, EntityBridge bridge, ErisBoat boat) {
        super(server, bridge);
        this.boat = boat;
        boat.adoptedBy(this);
    }

    @Override
    protected final Boat boatDelegate() {
        return boat;
    }
}
