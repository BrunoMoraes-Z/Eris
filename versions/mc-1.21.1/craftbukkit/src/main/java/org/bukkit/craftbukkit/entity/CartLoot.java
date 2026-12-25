// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.mc1211.paper.ErisLootableState;
import dev.brms.eris.mc1211.paper.Unsupported;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * The {@code Lootable} members of a container minecart, as Paper 1.21.1's {@code
 * PaperLootableEntity} (verified with {@code javap}): the two fields of the game's {@code
 * ContainerEntity}. Nothing is rolled. Paper also patches the game to save both a pending table and
 * the items; NeoForge's game saves one of them, so a table is refused on a cart that holds items.
 */
final class CartLoot {

    private CartLoot() {}

    static org.bukkit.loot.LootTable table(CraftEntity cart) {
        ResourceKey<LootTable> key = handle(cart).getLootTable();
        return ErisLootableState.tableOf(
                new dev.brms.eris.bridge.BlockLoot(
                        key == null ? null : key.location().toString(), 0));
    }

    static long seed(CraftEntity cart) {
        return handle(cart).getLootTableSeed();
    }

    static void set(CraftEntity cart, org.bukkit.loot.LootTable table, long seed) {
        write(handle(cart), table, seed);
    }

    /**
     * The two fields. A table on a cart that holds items is refused: the game saves one or the
     * other ({@code ContainerEntity#addChestVehicleSaveData}), so the items would be lost.
     */
    static void write(ContainerEntity handle, org.bukkit.loot.LootTable table, long seed) {
        if (table != null && !handle.getItemStacks().stream().allMatch(ItemStack::isEmpty)) {
            throw Unsupported.method("Lootable#setLootTable on a minecart that holds items");
        }
        handle.setLootTable(
                table == null
                        ? null
                        : ResourceKey.create(
                                Registries.LOOT_TABLE,
                                ResourceLocation.parse(table.getKey().toString())));
        handle.setLootTableSeed(seed);
    }

    private static ContainerEntity handle(CraftEntity cart) {
        return (ContainerEntity) cart.getHandle();
    }
}
