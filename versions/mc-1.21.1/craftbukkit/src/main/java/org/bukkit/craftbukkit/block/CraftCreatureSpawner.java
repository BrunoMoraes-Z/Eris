// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisCreatureSpawner;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.CreatureSpawner;

/** The {@code CreatureSpawner} state of a server with the CraftBukkit facade. */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftCreatureSpawner extends CraftCreatureSpawnerBase {

    private final ErisCreatureSpawner state;

    public CraftCreatureSpawner(
            CraftBlock block, ErisBlockData data, boolean placed, ErisCreatureSpawner state) {
        super(block, data, placed);
        this.state = state;
    }

    @Override
    protected CreatureSpawner creatureSpawnerDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }
}
