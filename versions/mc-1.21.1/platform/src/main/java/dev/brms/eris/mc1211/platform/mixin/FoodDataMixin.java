// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: the only {@code Math.max(int, int)} of {@code FoodData#tick} (the food level exhaustion
 * is about to set) and its two {@code heal} calls (fast first). Reason (ADR-043 section 3): the
 * food event may refuse or change the loss, and healing by food reports {@code SATIATED}. Cataclysm
 * wraps the same {@code heal} calls; the receiver is returned unchanged.
 */
@Mixin(value = FoodData.class, priority = ProtectionMixinPriority.VALUE)
abstract class FoodDataMixin {

    @ModifyExpressionValue(
            method = "tick",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$exhaustion(int level, @Local(argsOnly = true) Player player) {
        PlayerStateMixinSupport.Food hook = PlayerStateMixinSupport.food();
        return hook == null
                ? level
                : PlayerStateMixinSupport.exhaustion(hook, player, (FoodData) (Object) this, level);
    }

    @ModifyReceiver(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;heal(F)V",
                            ordinal = 0),
            require = 1)
    private Player eris$saturatedCause(Player receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.SATIATED, true);
        }
        return receiver;
    }

    @ModifyReceiver(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;heal(F)V",
                            ordinal = 1),
            require = 1)
    private Player eris$satiatedCause(Player receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.SATIATED, false);
        }
        return receiver;
    }
}
