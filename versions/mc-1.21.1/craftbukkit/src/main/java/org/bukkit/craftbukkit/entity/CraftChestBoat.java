// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisChestBoat;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.ChestBoat;

/** The facade wrapper of a chest boat (ADR-062). */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftChestBoat extends CraftChestBoatBase {

    public CraftChestBoat(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisChestBoat(server, bridge));
    }

    protected CraftChestBoat(CraftServer server, EntityBridge bridge, ErisChestBoat delegate) {
        super(server, bridge, delegate);
        this.typed = delegate;
    }

    private final ErisChestBoat typed;

    @Override
    protected final ChestBoat chestBoatDelegate() {
        return typed;
    }
}
