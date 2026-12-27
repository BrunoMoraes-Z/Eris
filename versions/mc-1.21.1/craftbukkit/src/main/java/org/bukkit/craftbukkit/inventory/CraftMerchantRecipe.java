// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import com.google.common.base.Preconditions;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;

/**
 * A trade on its way to the game, which ProtocolLib's trade converter builds with {@code
 * fromBukkit} and {@code toMinecraft} (signatures and behaviour of Paper 1.21.1 build 133, {@code
 * javap -c}). Differences from Paper: the offer is made anew by each {@link #toMinecraft()}, so
 * later changes to the recipe do not reach an offer already made; and the vanilla offer has no
 * place for {@code ignoreDiscounts}.
 */
public class CraftMerchantRecipe extends MerchantRecipe {

    public CraftMerchantRecipe(
            ItemStack result,
            int uses,
            int maxUses,
            boolean experienceReward,
            int experience,
            float priceMultiplier,
            int demand,
            int specialPrice,
            boolean ignoreDiscounts) {
        super(
                result,
                uses,
                maxUses,
                experienceReward,
                experience,
                priceMultiplier,
                demand,
                specialPrice,
                ignoreDiscounts);
    }

    /** The recipe itself when it already is one of these, otherwise a copy. */
    public static CraftMerchantRecipe fromBukkit(MerchantRecipe recipe) {
        if (recipe instanceof CraftMerchantRecipe craft) {
            return craft;
        }
        CraftMerchantRecipe craft =
                new CraftMerchantRecipe(
                        recipe.getResult(),
                        recipe.getUses(),
                        recipe.getMaxUses(),
                        recipe.hasExperienceReward(),
                        recipe.getVillagerExperience(),
                        recipe.getPriceMultiplier(),
                        recipe.getDemand(),
                        recipe.getSpecialPrice(),
                        recipe.shouldIgnoreDiscounts());
        craft.setIngredients(recipe.getIngredients());
        return craft;
    }

    /** The game's offer of this trade. */
    public MerchantOffer toMinecraft() {
        List<ItemStack> ingredients = getIngredients();
        Preconditions.checkState(!ingredients.isEmpty(), "No offered ingredients");
        MerchantOffer offer =
                new MerchantOffer(
                        cost(ingredients.get(0)),
                        second(ingredients).map(CraftMerchantRecipe::cost),
                        CraftItemStack.asNMSCopy(getResult()),
                        getUses(),
                        getMaxUses(),
                        getVillagerExperience(),
                        getPriceMultiplier(),
                        getDemand());
        offer.setSpecialPriceDiff(getSpecialPrice());
        return hasExperienceReward() ? offer : withoutReward(offer, registries());
    }

    /**
     * The second ingredient that asks for something. An empty one is no second ingredient: the game
     * has no cost of nothing, and its codec refuses one.
     */
    static Optional<ItemStack> second(List<ItemStack> ingredients) {
        return ingredients.size() > 1
                ? Optional.ofNullable(ingredients.get(1)).filter(stack -> !stack.isEmpty())
                : Optional.empty();
    }

    private static ItemCost cost(ItemStack ingredient) {
        net.minecraft.world.item.ItemStack stack = CraftItemStack.asNMSCopy(ingredient);
        DataComponentPredicate components =
                DataComponentPredicate.allOf(
                        PatchedDataComponentMap.fromPatch(
                                DataComponentMap.EMPTY, stack.getComponentsPatch()));
        return new ItemCost(stack.getItemHolder(), stack.getCount(), components, stack);
    }

    private static HolderLookup.Provider registries() {
        return ((CraftServer) Bukkit.getServer()).getServer().registryAccess();
    }

    /**
     * The vanilla offer has no public way to be made without the experience reward, so it goes
     * through the game's own codec with the one field changed.
     */
    static MerchantOffer withoutReward(MerchantOffer offer, HolderLookup.Provider registries) {
        RegistryOps<net.minecraft.nbt.Tag> ops =
                registries.createSerializationContext(NbtOps.INSTANCE);
        CompoundTag tag = (CompoundTag) MerchantOffer.CODEC.encodeStart(ops, offer).getOrThrow();
        tag.putBoolean("rewardExp", false);
        return MerchantOffer.CODEC.parse(ops, tag).getOrThrow();
    }
}
