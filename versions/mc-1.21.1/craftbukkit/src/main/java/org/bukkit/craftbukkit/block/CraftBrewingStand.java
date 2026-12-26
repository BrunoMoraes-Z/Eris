// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisBrewingStand;
import dev.brms.eris.mc1211.paper.SnapshotItems;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.BrewingStand;

/** The {@code BrewingStand} state of a server with the CraftBukkit facade (ADR-063). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftBrewingStand extends CraftBrewingStandBase {

    private final ErisBrewingStand state;

    public CraftBrewingStand(
            CraftBlock block, ErisBlockData data, boolean placed, ErisBrewingStand state) {
        super(block, data, placed);
        this.state = state;
        state.adoptedBy(this);
    }

    @Override
    protected BrewingStand brewingStandDelegate() {
        return state;
    }

    @Override
    public StateData stateData() {
        return state.stateData();
    }

    @Override
    public SnapshotItems snapshotItems() {
        return state.snapshotItems();
    }

    @Override
    public void adoptSnapshotItems(SnapshotItems items) {
        state.adoptSnapshotItems(items);
    }
}
