// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import org.bukkit.inventory.Inventory;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;

/** A container state that can also hold a pending loot table (ADR-022 Amendment E). */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public abstract class ErisLootContainerState extends ErisContainerBlockState implements Lootable {

    private StateLoot loot;

    protected ErisLootContainerState(
            ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    /** Called once by the constructor of the concrete class. */
    protected final void initLoot(BlockLoot captured) {
        this.loot = new StateLoot(captured);
    }

    @Override
    public Inventory getInventory() {
        return liveInventory();
    }

    @Override
    public Inventory getSnapshotInventory() {
        return detachedInventory();
    }

    @Override
    public BlockLoot capturedLoot() {
        return loot.value();
    }

    @Override
    public BlockLoot changedLoot() {
        return loot.changed();
    }

    protected void copiedChange() {
        loot.markChanged();
    }

    @Override
    public LootTable getLootTable() {
        return loot.table();
    }

    @Override
    public long getSeed() {
        return loot.seed();
    }

    @Override
    public void setLootTable(LootTable table) {
        loot.setTable(table);
    }

    @Override
    public void setLootTable(LootTable table, long seed) {
        loot.set(table, seed);
    }

    @Override
    public void setSeed(long seed) {
        loot.setSeed(seed);
    }
}
