// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.bukkit.NamespacedKey;
import org.bukkit.loot.LootTable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A loot table on a cart with items would lose them at the next save of the game. */
class CartLootTest {

    private final NonNullList<ItemStack> items = NonNullList.withSize(3, ItemStack.EMPTY);
    private final List<String> writes = new ArrayList<>();

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        // NeoForge reads the mods' feature flags while the game boots: there are none here.
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    private ContainerEntity cart() {
        return (ContainerEntity)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {ContainerEntity.class},
                        (proxy, method, args) -> {
                            if (method.getReturnType() == NonNullList.class) {
                                return items;
                            }
                            writes.add(String.valueOf(args[0]));
                            return null;
                        });
    }

    private static LootTable table() {
        return (LootTable)
                Proxy.newProxyInstance(
                        CartLootTest.class.getClassLoader(),
                        new Class<?>[] {LootTable.class},
                        (proxy, method, args) ->
                                NamespacedKey.fromString("minecraft:chests/simple_dungeon"));
    }

    @Test
    void aTableOnACartThatHoldsItemsIsRefusedBeforeAnyChange() {
        items.set(1, new ItemStack(Items.DIAMOND, 3));

        assertThatThrownBy(() -> CartLoot.write(cart(), table(), 5))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThat(writes).isEmpty();
    }

    @Test
    void anEmptyCartTakesATableAndAFullOneMayBeCleared() {
        CartLoot.write(cart(), table(), 5);
        assertThat(writes).hasSize(2).last().isEqualTo("5");

        writes.clear();
        items.set(0, new ItemStack(Items.DIAMOND));
        CartLoot.write(cart(), null, 0);

        assertThat(writes).containsExactly("null", "0");
    }
}
