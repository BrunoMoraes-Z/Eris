// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: the {@code FoodData#eat} call of {@code Player#eat} and the {@code heal} call of {@code
 * Player#aiStep}. Reason (ADR-043 section 3): the food event may refuse or change what an eaten
 * item gives, and peaceful healing reports the cause {@code REGEN}. No NeoForge event exists.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerFoodMixin {

    @WrapWithCondition(
            method =
                    "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/food/FoodData;eat(Lnet/minecraft/world/food/FoodProperties;)V"),
            require = 1)
    private boolean eris$itemMeal(
            FoodData data, FoodProperties food, @Local(argsOnly = true) ItemStack stack) {
        PlayerStateMixinSupport.Food hook = PlayerStateMixinSupport.food();
        return hook == null
                || PlayerStateMixinSupport.itemMeal(
                        hook, (Player) (Object) this, data, food, stack);
    }

    @ModifyReceiver(
            method = "aiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;heal(F)V"),
            require = 1)
    private Player eris$peacefulCause(Player receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.REGEN, false);
        }
        return receiver;
    }
}
