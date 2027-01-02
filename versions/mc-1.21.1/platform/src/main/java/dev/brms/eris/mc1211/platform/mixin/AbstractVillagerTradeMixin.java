// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code rewardTradeXp} call of {@code AbstractVillager#notifyTrade}. Reason: {@code
 * setRewardExp(false)} of {@code PlayerTradeEvent}, which on Paper skips the whole reward (ADR-071
 * track I6). The rest of {@code notifyTrade} runs.
 */
@Mixin(value = AbstractVillager.class, priority = 1000)
abstract class AbstractVillagerTradeMixin {

    @WrapWithCondition(
            method = "notifyTrade",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/npc/AbstractVillager;rewardTradeXp("
                                            + "Lnet/minecraft/world/item/trading/MerchantOffer;)V"),
            require = 1)
    private boolean eris$reward(AbstractVillager villager, MerchantOffer offer) {
        TradeMixinSupport.Take take = TradeMixinSupport.running();
        return take == null || take.rewardTrade() || take.offer() != offer;
    }
}
