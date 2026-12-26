// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import org.bukkit.entity.Vehicle;

/**
 * A mod's vehicle that is neither a boat nor a minecart, a flying carpet for example (ADR-062): a
 * {@code Vehicle} and nothing more.
 */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class ErisVehicle extends ErisEntity implements Vehicle {

    public ErisVehicle(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
