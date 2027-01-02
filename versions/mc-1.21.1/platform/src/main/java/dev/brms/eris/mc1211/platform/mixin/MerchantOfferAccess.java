// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.Optional;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the fields of {@code MerchantOffer}. Reason: a plugin edits the merchant's own offer in a
 * purchase event (ADR-071 G5), and the offer stays the same object, a mod's subclass included.
 * Nothing is injected.
 */
@Mixin(value = MerchantOffer.class, priority = ProtectionMixinPriority.VALUE)
public interface MerchantOfferAccess {

    @Mutable
    @Accessor("baseCostA")
    void eris$costA(ItemCost cost);

    @Mutable
    @Accessor("costB")
    void eris$costB(Optional<ItemCost> cost);

    @Accessor("uses")
    void eris$uses(int uses);

    @Mutable
    @Accessor("maxUses")
    void eris$maxUses(int maxUses);

    @Mutable
    @Accessor("rewardExp")
    void eris$rewardExperience(boolean reward);

    @Accessor("specialPriceDiff")
    void eris$specialPrice(int specialPrice);

    @Accessor("demand")
    void eris$demand(int demand);

    @Mutable
    @Accessor("priceMultiplier")
    void eris$priceMultiplier(float multiplier);

    @Mutable
    @Accessor("xp")
    void eris$experience(int experience);
}
