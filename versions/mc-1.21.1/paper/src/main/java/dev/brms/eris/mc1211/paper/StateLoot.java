// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import org.bukkit.loot.LootTable;

/**
 * The pending loot a block state holds (ADR-022 Amendment E, ADR-051): what was captured, then what
 * the plugin set. Only a value the plugin set is written back by {@code update}: the state holds no
 * items, so writing an untouched table could refill a chest opened in between.
 */
final class StateLoot {

    private volatile BlockLoot value;
    private volatile boolean changed;

    StateLoot(BlockLoot captured) {
        this.value = captured;
    }

    BlockLoot value() {
        return value;
    }

    /** What {@code update} writes, or null; without a table the seed is 0, as Paper writes it. */
    BlockLoot changed() {
        BlockLoot now = value;
        if (!changed) {
            return null;
        }
        return now.table() == null ? new BlockLoot(null, 0) : now;
    }

    /** A copy of a changed state is changed too. */
    void markChanged() {
        changed = value != null;
    }

    LootTable table() {
        return ErisLootableState.tableOf(value);
    }

    long seed() {
        BlockLoot now = value;
        return now == null ? 0 : now.seed();
    }

    void setTable(LootTable table) {
        set(table, seed());
    }

    void set(LootTable table, long seed) {
        value = new BlockLoot(table == null ? null : table.getKey().toString(), seed);
        changed = true;
    }

    void setSeed(long seed) {
        BlockLoot now = value;
        value = new BlockLoot(now == null ? null : now.table(), seed);
        changed = true;
    }
}
