// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisHopper;
import dev.brms.eris.mc1211.paper.SnapshotItems;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Hopper;

/** The hopper state of a server with the CraftBukkit facade (ADR-039). */
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "removal",
    "this-escape"
}) // erased stubs inherited from the binding
public class CraftHopper extends CraftHopperBase {

    private final ErisHopper hopper;

    public CraftHopper(CraftBlock block, ErisBlockData data, boolean placed, ErisHopper hopper) {
        super(block, data, placed);
        this.hopper = hopper;
        hopper.adoptedBy(this);
    }

    @Override
    protected Hopper hopperDelegate() {
        return hopper;
    }

    @Override
    public StateData stateData() {
        return hopper.stateData();
    }

    @Override
    public BlockLoot capturedLoot() {
        return hopper.capturedLoot();
    }

    @Override
    public BlockLoot changedLoot() {
        return hopper.changedLoot();
    }

    @Override
    public SnapshotItems snapshotItems() {
        return hopper.snapshotItems();
    }

    @Override
    public void adoptSnapshotItems(SnapshotItems items) {
        hopper.adoptSnapshotItems(items);
    }
}
