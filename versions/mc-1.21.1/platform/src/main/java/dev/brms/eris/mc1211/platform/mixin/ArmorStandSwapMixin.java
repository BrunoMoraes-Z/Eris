// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-071 I1: an exchange with an armour stand ({@code PlayerArmorStandManipulateEvent}). */
@Mixin(value = ArmorStand.class, priority = ProtectionMixinPriority.VALUE)
abstract class ArmorStandSwapMixin {

    /**
     * Target: the {@code hasInfiniteMaterials} call of {@code swapItem}, right after the tests of
     * the disabled slots and before the first branch that moves anything. Reason: where Paper asks;
     * a refusal answers true, as there.
     */
    @Inject(
            method = "swapItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;hasInfiniteMaterials()Z"),
            cancellable = true,
            require = 1)
    private void eris$swap(
            Player player,
            EquipmentSlot slot,
            ItemStack held,
            InteractionHand hand,
            CallbackInfoReturnable<Boolean> callback) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.stand();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked != null
                && handler.standRefused(asked, (ArmorStand) (Object) this, slot, held, hand)) {
            callback.setReturnValue(true);
        }
    }
}
