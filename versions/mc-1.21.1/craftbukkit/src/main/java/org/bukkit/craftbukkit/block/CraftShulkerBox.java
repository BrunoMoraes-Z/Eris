// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisShulkerBox;
import dev.brms.eris.mc1211.paper.SnapshotItems;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.ShulkerBox;

/** The {@code ShulkerBox} state of a server with the CraftBukkit facade (ADR-063). */
@SuppressWarnings({"unchecked", "deprecation", "removal", "this-escape"}) // erased stubs
public class CraftShulkerBox extends CraftShulkerBoxBase {

    private final ErisShulkerBox state;

    public CraftShulkerBox(
            CraftBlock block, ErisBlockData data, boolean placed, ErisShulkerBox state) {
        super(block, data, placed);
        this.state = state;
        state.adoptedBy(this);
    }

    @Override
    protected ShulkerBox shulkerBoxDelegate() {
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
