// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code Slot#mayPickup} calls of {@code AbstractContainerMenu#doClick}. Reason: a
 * number key or the offhand key moves a trade result into an empty slot without {@code
 * Slot#remove}; there a yes is always followed by the take (ADR-071 track I6). {@code mayPickup}
 * itself never asks.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1100)
abstract class MerchantSwapMixin {

    @WrapOperation(
            method = "doClick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/Slot;mayPickup("
                                            + "Lnet/minecraft/world/entity/player/Player;)Z"),
            require = 1)
    private boolean eris$askSwap(
            Slot slot,
            Player player,
            Operation<Boolean> original,
            @Local(argsOnly = true, ordinal = 1) int button,
            @Local(argsOnly = true) ClickType type) {
        boolean may = original.call(slot, player);
        if (TradeMixinSupport.handler() == null && slot instanceof MerchantResultSlot) {
            TradeMixinSupport.forget(slot);
        }
        if (!may
                || type != ClickType.SWAP
                || TradeMixinSupport.handler() == null
                || !(slot instanceof MerchantResultSlot)
                || !slot.hasItem()
                || !player.getInventory().getItem(button).isEmpty()) {
            return may;
        }
        if (!TradeMixinSupport.allow(player, slot)) {
            return false;
        }
        // The game writes over the target slot, so what a handler put there has to stay.
        if (!player.getInventory().getItem(button).isEmpty()) {
            TradeMixinSupport.forget(slot);
            player.containerMenu.sendAllDataToRemote();
            return false;
        }
        return true;
    }
}
