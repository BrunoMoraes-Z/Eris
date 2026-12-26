// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Vehicle;

/** The facade wrapper of a vehicle (ADR-062): a mod's, or the base of the boats. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftVehicle extends CraftEntity implements Vehicle {

    public CraftVehicle(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
