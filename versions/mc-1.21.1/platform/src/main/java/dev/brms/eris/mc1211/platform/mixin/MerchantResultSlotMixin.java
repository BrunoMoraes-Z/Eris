// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code MerchantResultSlot#remove} and {@code #onTake}. Reason: {@code
 * PlayerPurchaseEvent} and {@code PlayerTradeEvent} (ADR-071 track I6). {@code remove} is where a
 * click or a drop takes the result, so the question is there, before the slot gives anything;
 * {@code onTake} pays and counts what was answered.
 */
@Mixin(value = MerchantResultSlot.class, priority = 1100)
abstract class MerchantResultSlotMixin implements TradeMixinSupport.Answered {

    @Shadow @Final private Player player;

    @Unique private TradeMixinSupport.Take eris$answer;

    @Override
    public void eris$answer(TradeMixinSupport.Take take) {
        eris$answer = take;
    }

    @WrapMethod(method = "remove")
    private ItemStack eris$ask(int amount, Operation<ItemStack> original) {
        if (TradeMixinSupport.handler() == null) {
            eris$answer = null;
            return original.call(amount);
        }
        Slot self = (Slot) (Object) this;
        if (!TradeMixinSupport.allow(player, self)) {
            return ItemStack.EMPTY;
        }
        return original.call(amount);
    }

    @WrapMethod(method = "onTake")
    private void eris$take(Player taker, ItemStack stack, Operation<Void> original) {
        // An answer outlives no listener, and a take without one of its own, made from inside
        // another, is not paid with the outer one's.
        TradeMixinSupport.Take take = TradeMixinSupport.handler() == null ? null : eris$answer;
        eris$answer = null;
        TradeMixinSupport.Take before = TradeMixinSupport.run(take);
        try {
            original.call(taker, stack);
        } finally {
            TradeMixinSupport.run(before);
        }
    }

    @WrapOperation(
            method = "onTake",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/MerchantContainer;"
                                            + "getActiveOffer()"
                                            + "Lnet/minecraft/world/item/trading/MerchantOffer;"),
            require = 1)
    private MerchantOffer eris$answered(
            MerchantContainer container, Operation<MerchantOffer> original) {
        TradeMixinSupport.Take take = TradeMixinSupport.running();
        return take == null ? original.call(container) : take.offer();
    }
}
