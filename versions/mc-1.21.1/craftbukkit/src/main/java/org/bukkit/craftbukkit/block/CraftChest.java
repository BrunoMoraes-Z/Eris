// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisChest;
import dev.brms.eris.mc1211.paper.SnapshotItems;
import dev.brms.eris.mc1211.paper.StateData;
import org.bukkit.block.Chest;

/**
 * The chest state of a server with the CraftBukkit facade (ADR-022 Amendment E): a {@link
 * CraftBlockState} that is a {@code Chest}. The inventory and the captured loot are those of the
 * binding's chest state it owns.
 */
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "removal",
    "this-escape"
}) // erased stubs inherited from the binding
public class CraftChest extends CraftChestBase {

    private final ErisChest chest;

    public CraftChest(CraftBlock block, ErisBlockData data, boolean placed, ErisChest chest) {
        super(block, data, placed);
        this.chest = chest;
        chest.adoptedBy(this);
    }

    @Override
    protected Chest chestDelegate() {
        return chest;
    }

    @Override
    public StateData stateData() {
        return chest.stateData();
    }

    @Override
    public BlockLoot capturedLoot() {
        return chest.capturedLoot();
    }

    @Override
    public BlockLoot changedLoot() {
        return chest.changedLoot();
    }

    @Override
    public SnapshotItems snapshotItems() {
        return chest.snapshotItems();
    }

    @Override
    public void adoptSnapshotItems(SnapshotItems items) {
        chest.adoptSnapshotItems(items);
    }
}
