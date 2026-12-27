// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBed;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Bed;

/** The {@code Bed} state of a server with the CraftBukkit facade (ADR-063). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftBed extends CraftBedBase {

    private final ErisBed state;

    public CraftBed(CraftBlock block, ErisBlockData data, boolean placed, ErisBed state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected Bed bedDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
