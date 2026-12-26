// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.PlayerActionMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code LivingEntity#completeUsingItem}, server players. Reason (ADR-043 section 4):
 * {@code PlayerItemConsumeEvent} must be asked before the item acts, and may refuse the use, use
 * another stack or replace what is left in the hand. NeoForge's {@code LivingEntityUseItemEvent}
 * comes after the item acted. The answer of one call travels between the three hooks as a shared
 * local, so nothing outlives the call.
 */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingEntityConsumeMixin {

    @ModifyExpressionValue(
            method = "completeUsingItem",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;isUsingItem()Z",
                            ordinal = 1),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$consume(
            boolean using, @Share("eris$meal") LocalRef<PlayerActionMixinSupport.Meal> meal) {
        PlayerActionMixinSupport.Consume hook = PlayerActionMixinSupport.consume();
        return hook == null || !using
                ? using
                : PlayerActionMixinSupport.completeUse(hook, (LivingEntity) (Object) this, meal);
    }

    @ModifyReceiver(
            method = "completeUsingItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;finishUsingItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$usedStack(
            ItemStack receiver,
            Level level,
            LivingEntity entity,
            @Share("eris$meal") LocalRef<PlayerActionMixinSupport.Meal> meal) {
        PlayerActionMixinSupport.Meal answer = meal.get();
        return answer == null || answer.used() == null ? receiver : answer.used();
    }

    @ModifyExpressionValue(
            method = "completeUsingItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onItemUseFinish(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private ItemStack eris$replacement(
            ItemStack result, @Share("eris$meal") LocalRef<PlayerActionMixinSupport.Meal> meal) {
        PlayerActionMixinSupport.Meal answer = meal.get();
        return answer == null || answer.replacement() == null ? result : answer.replacement();
    }

    @Inject(
            method = "completeUsingItem",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;stopUsingItem()V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$resendInventory(
            CallbackInfo callback,
            @Share("eris$meal") LocalRef<PlayerActionMixinSupport.Meal> meal) {
        PlayerActionMixinSupport.Meal asked = meal.get();
        if (asked != null) {
            PlayerActionMixinSupport.completedUse((LivingEntity) (Object) this, asked);
        }
    }
}
