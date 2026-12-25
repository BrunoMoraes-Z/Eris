// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedHopper;
import org.bukkit.block.Hopper;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.loot.LootTable;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * A hopper state (ADR-039): protection plugins branch on {@code instanceof Hopper}. The inventory
 * is live, not a snapshot; the loot is what was pending when the state was made (ADR-022 Amendment
 * E). {@code update} writes the loot a plugin set. The transfer cooldown and lock are not
 * implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisHopper extends UnsupportedHopper {

    private final StateLoot loot;
    private final StateData pluginData;
    private volatile Hopper holder = this;

    ErisHopper(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed);
        this.loot = new StateLoot(captured);
        this.pluginData = pluginData;
    }

    /** The object plugins hold when this one only does the work for it (the CraftBukkit facade). */
    public void adoptedBy(Hopper outer) {
        this.holder = outer;
    }

    @Override
    public StateData stateData() {
        return pluginData;
    }

    @Override
    public PersistentDataContainer getPersistentDataContainer() {
        return pluginData.container();
    }

    @Override
    public boolean isSnapshot() {
        return !pluginData.isLive();
    }

    @Override
    public BlockLoot capturedLoot() {
        return loot.value();
    }

    @Override
    public BlockLoot changedLoot() {
        return loot.changed();
    }

    void copiedChange() {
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

    @Override
    public Inventory getInventory() {
        return Containers.of(this, holder, InventoryType.HOPPER);
    }

    @Override
    public Inventory getSnapshotInventory() {
        return getInventory();
    }
}
