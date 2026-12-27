// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The offer of a trade without experience reward, which goes through the game's codec. */
class CraftMerchantRecipeTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void anEmptySecondIngredientIsNone() {
        // A stack of a type needs a server; only its emptiness matters here.
        var first = stack(false);
        var book = stack(false);
        var empty = stack(true);
        assertThat(CraftMerchantRecipe.second(List.of(first))).isEmpty();
        assertThat(CraftMerchantRecipe.second(List.of(first, empty))).isEmpty();
        assertThat(CraftMerchantRecipe.second(List.of(first, book))).containsSame(book);
    }

    private static org.bukkit.inventory.ItemStack stack(boolean empty) {
        return new org.bukkit.inventory.ItemStack() {
            @Override
            public boolean isEmpty() {
                return empty;
            }
        };
    }

    @Test
    void anOfferWithoutTheRewardKeepsEverythingElse() {
        MerchantOffer offer =
                new MerchantOffer(
                        new ItemCost(Items.EMERALD, 4),
                        Optional.of(new ItemCost(Items.BOOK)),
                        new net.minecraft.world.item.ItemStack(Items.STICK, 2),
                        1,
                        7,
                        3,
                        0.5f,
                        2);
        offer.setSpecialPriceDiff(-1);
        RegistryAccess registries =
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        MerchantOffer copy = CraftMerchantRecipe.withoutReward(offer, registries);
        assertThat(copy.shouldRewardExp()).isFalse();
        assertThat(copy.getUses()).isEqualTo(1);
        assertThat(copy.getMaxUses()).isEqualTo(7);
        assertThat(copy.getXp()).isEqualTo(3);
        assertThat(copy.getPriceMultiplier()).isEqualTo(0.5f);
        assertThat(copy.getDemand()).isEqualTo(2);
        assertThat(copy.getSpecialPriceDiff()).isEqualTo(-1);
        assertThat(copy.getBaseCostA().getCount()).isEqualTo(4);
        assertThat(copy.getCostB().getItem()).isEqualTo(Items.BOOK);
        assertThat(copy.getResult().getCount()).isEqualTo(2);
    }
}
