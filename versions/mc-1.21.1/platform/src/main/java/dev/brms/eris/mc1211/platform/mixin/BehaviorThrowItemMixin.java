// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code addFreshEntity} of {@code
 * BehaviorUtils#throwItem}. Reason: what a villager, piglin or allay throws.
 */
@Mixin(value = BehaviorUtils.class, priority = ProtectionMixinPriority.VALUE)
abstract class BehaviorThrowItemMixin {

    @WrapWithCondition(
            method =
                    "throwItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private static boolean eris$drop(
            Level level, Entity item, @Local(argsOnly = true) LivingEntity thrower) {
        return ItemUseMixinSupport.mayDrop(thrower, (ItemEntity) item);
    }
}
