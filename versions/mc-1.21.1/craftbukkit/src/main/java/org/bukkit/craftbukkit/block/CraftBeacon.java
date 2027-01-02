// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBeacon;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Beacon;

/** The {@code Beacon} state of a server with the CraftBukkit facade (ADR-071 W2). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftBeacon extends CraftBeaconBase {

    private final ErisBeacon state;

    public CraftBeacon(CraftBlock block, ErisBlockData data, boolean placed, ErisBeacon state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected Beacon beaconDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
