// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code FoodData#eat} call of {@code SaturationMobEffect#applyEffectTick}. Reason
 * (ADR-043 section 3): the food event may refuse or change what the effect adds.
 */
@Mixin(
        targets = "net.minecraft.world.effect.SaturationMobEffect",
        priority = ProtectionMixinPriority.VALUE)
abstract class SaturationMobEffectMixin {

    @WrapWithCondition(
            method = "applyEffectTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(IF)V"),
            require = 1)
    private boolean eris$saturation(
            FoodData data,
            int nutrition,
            float saturationModifier,
            @Local(argsOnly = true) LivingEntity entity) {
        PlayerStateMixinSupport.Food hook = PlayerStateMixinSupport.food();
        return hook == null
                || !(entity instanceof Player player)
                || PlayerStateMixinSupport.meal(hook, player, data, nutrition, saturationModifier);
    }
}
