// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisLootableState;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;

/**
 * The state of another block that can hold a loot table (a barrel, a hopper, a mod's crate) on a
 * server with the CraftBukkit facade (ADR-022 Amendment E): {@link Lootable} and nothing more. The
 * behaviour is the binding's {@link ErisLootableState}, which this class cannot extend.
 */
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "removal"
}) // erased stubs inherited from the binding
public class CraftLootableState extends CraftTileState implements Lootable {

    private final ErisLootableState loot;

    public CraftLootableState(
            CraftBlock block, ErisBlockData data, boolean placed, ErisLootableState loot) {
        super(block, data, placed, loot);
        this.loot = loot;
    }

    @Override
    public BlockLoot capturedLoot() {
        return loot.capturedLoot();
    }

    @Override
    public BlockLoot changedLoot() {
        return loot.changedLoot();
    }

    @Override
    public LootTable getLootTable() {
        return loot.getLootTable();
    }

    @Override
    public long getSeed() {
        return loot.getSeed();
    }

    @Override
    public void setLootTable(LootTable table) {
        loot.setLootTable(table);
    }

    @Override
    public void setLootTable(LootTable table, long seed) {
        loot.setLootTable(table, seed);
    }

    @Override
    public void setSeed(long seed) {
        loot.setSeed(seed);
    }
}
