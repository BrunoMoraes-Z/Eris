// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code MerchantOffer#increaseUses} and {@code #shouldRewardExp}. Reason: {@code
 * setIncreaseTradeUses(false)} of the purchase events and a replaced trade without experience
 * (ADR-071 track I6). Both act only on the offer of the take that is running, on whatever merchant.
 */
@Mixin(value = MerchantOffer.class, priority = 1000)
abstract class MerchantOfferTradeMixin {

    @WrapMethod(method = "increaseUses")
    private void eris$countUse(Operation<Void> original) {
        TradeMixinSupport.Take take = TradeMixinSupport.running();
        if (take == null || take.countUse() || take.offer() != (Object) this) {
            original.call();
        }
    }

    @ModifyReturnValue(method = "shouldRewardExp", at = @At("RETURN"), require = 1)
    private boolean eris$orb(boolean original) {
        TradeMixinSupport.Take take = TradeMixinSupport.running();
        return original && (take == null || take.orb() || take.offer() != (Object) this);
    }
}
