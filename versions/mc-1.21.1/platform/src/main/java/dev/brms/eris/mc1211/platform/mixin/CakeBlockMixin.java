// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.block.CakeBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code FoodData#eat} call of {@code CakeBlock#eat} (candle cakes included). Reason
 * (ADR-043 section 3): the food event may refuse or change what a slice gives; the slice is eaten
 * all the same.
 */
@Mixin(value = CakeBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class CakeBlockMixin {

    @WrapWithCondition(
            method = "eat",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(IF)V"),
            require = 1)
    private static boolean eris$cake(
            FoodData data,
            int nutrition,
            float saturationModifier,
            @Local(argsOnly = true) Player player) {
        PlayerStateMixinSupport.Food hook = PlayerStateMixinSupport.food();
        return hook == null
                || PlayerStateMixinSupport.meal(hook, player, data, nutrition, saturationModifier);
    }
}
