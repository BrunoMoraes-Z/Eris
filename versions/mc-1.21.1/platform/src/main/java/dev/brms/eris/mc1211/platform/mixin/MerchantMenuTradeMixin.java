// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code moveItemStackTo} calls of {@code MerchantMenu#quickMoveStack}. Reason: a
 * shift-click moves the result before {@code onTake}, so the trade is asked about before the move,
 * and only when it has room (ADR-071 track I6). A refusal is the game's "nothing moved".
 */
@Mixin(value = MerchantMenu.class, priority = 1100)
abstract class MerchantMenuTradeMixin {

    @WrapOperation(
            method = "quickMoveStack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/MerchantMenu;moveItemStackTo("
                                            + "Lnet/minecraft/world/item/ItemStack;IIZ)Z"),
            require = 4)
    private boolean eris$askShiftClick(
            MerchantMenu menu,
            ItemStack stack,
            int start,
            int end,
            boolean reverse,
            Operation<Boolean> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) int index) {
        if (index == 2 && TradeMixinSupport.handler() == null) {
            TradeMixinSupport.forget(menu.getSlot(index));
        }
        if (index != 2
                || TradeMixinSupport.handler() == null
                || !TradeMixinSupport.hasRoom(menu, stack, start, end)) {
            return original.call(menu, stack, start, end, reverse);
        }
        Slot result = menu.getSlot(index);
        if (!TradeMixinSupport.allow(player, result)) {
            return false;
        }
        boolean moved = original.call(menu, stack, start, end, reverse);
        if (!moved) {
            TradeMixinSupport.forget(result);
        }
        return moved;
    }
}
