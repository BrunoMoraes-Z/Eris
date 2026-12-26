// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import org.bukkit.NamespacedKey;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;

/**
 * The state of a block that can hold a loot table and has no typed state of its own (a decorated
 * pot, a mod's crate): a {@code TileState} that is {@link Lootable} (ADR-022 Amendment E). The loot
 * is what was pending when the state was made or what the plugin set since; it is never rolled.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisLootableState extends ErisTileState implements Lootable {

    private final StateLoot loot;

    ErisLootableState(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        this.loot = new StateLoot(captured);
    }

    /** The loot table of a captured value; {@code null} when none was pending. */
    public static LootTable tableOf(BlockLoot loot) {
        if (loot == null || loot.table() == null) {
            return null;
        }
        NamespacedKey key = NamespacedKey.fromString(loot.table());
        return key == null ? null : new ErisLootTable(key);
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
}
