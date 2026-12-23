// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Collection;
import java.util.Objects;
import java.util.Random;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;

/**
 * The loot table a container still holds, by key (ADR-022 Amendment E). It is compared by key, as
 * Paper's {@code CraftLootTable}. Rolling it is not supported: a rolled container would not be the
 * one the player opens. Known difference: Paper answers {@code null} for a key no loot table has,
 * this answers the key.
 */
record ErisLootTable(NamespacedKey key) implements LootTable {

    @Override
    public NamespacedKey getKey() {
        return key;
    }

    @Override
    public Collection<ItemStack> populateLoot(Random random, LootContext context) {
        throw Unsupported.method("LootTable#populateLoot(Random, LootContext)");
    }

    @Override
    public void fillInventory(Inventory inventory, Random random, LootContext context) {
        throw Unsupported.method("LootTable#fillInventory(Inventory, Random, LootContext)");
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LootTable table && table.getKey().equals(key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key);
    }

    @Override
    public String toString() {
        return key.toString();
    }
}
