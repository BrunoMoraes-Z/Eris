// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import org.bukkit.NamespacedKey;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;

/**
 * The state of a block that can hold a loot table and has no typed state of its own (a barrel, a
 * hopper, a mod's crate): {@link Lootable} and nothing more (ADR-022 Amendment E). The loot is what
 * was pending when the state was made; it is never rolled.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisLootableState extends ErisBlockState implements Lootable {

    private final BlockLoot loot;

    ErisLootableState(ErisBlock block, ErisBlockData data, boolean placed, BlockLoot loot) {
        super(block, data, placed);
        this.loot = loot;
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
        return loot;
    }

    @Override
    public LootTable getLootTable() {
        return tableOf(loot);
    }

    @Override
    public long getSeed() {
        return loot.seed();
    }

    @Override
    public void setLootTable(LootTable table) {
        throw Unsupported.method("Lootable#setLootTable(LootTable)");
    }

    @Override
    public void setLootTable(LootTable table, long seed) {
        throw Unsupported.method("Lootable#setLootTable(LootTable, long)");
    }

    @Override
    public void setSeed(long seed) {
        throw Unsupported.method("Lootable#setSeed(long)");
    }
}
