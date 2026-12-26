// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisDropper;
import dev.brms.eris.mc1211.paper.SnapshotItems;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Dropper;

/** The {@code Dropper} state of a server with the CraftBukkit facade (ADR-063). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftDropper extends CraftDropperBase {

    private final ErisDropper state;

    public CraftDropper(CraftBlock block, ErisBlockData data, boolean placed, ErisDropper state) {
        super(block, data, placed);
        this.state = state;
        state.adoptedBy(this);
    }

    @Override
    protected Dropper dropperDelegate() {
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

    @Override
    public BlockLoot capturedLoot() {
        return state.capturedLoot();
    }

    @Override
    public BlockLoot changedLoot() {
        return state.changedLoot();
    }
}
