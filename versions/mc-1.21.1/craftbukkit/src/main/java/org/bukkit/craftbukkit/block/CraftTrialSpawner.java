// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisTrialSpawner;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.TrialSpawner;

/** The {@code TrialSpawner} state of a server with the CraftBukkit facade (ADR-071 W1). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftTrialSpawner extends CraftTrialSpawnerBase {

    private final ErisTrialSpawner state;

    public CraftTrialSpawner(
            CraftBlock block, ErisBlockData data, boolean placed, ErisTrialSpawner state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected TrialSpawner trialSpawnerDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
