// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisEndGateway;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.EndGateway;

/** The {@code EndGateway} state of a server with the CraftBukkit facade (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftEndGateway extends CraftEndGatewayBase {

    private final ErisEndGateway state;

    public CraftEndGateway(
            CraftBlock block, ErisBlockData data, boolean placed, ErisEndGateway state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected EndGateway endGatewayDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
