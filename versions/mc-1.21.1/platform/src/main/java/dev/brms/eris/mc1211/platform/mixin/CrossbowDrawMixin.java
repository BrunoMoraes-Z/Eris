// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code useAmmo} in {@code ProjectileWeaponItem#draw}. Reason: a crossbow loaded without
 * using up the ammunition ({@code EntityLoadCrossbowEvent#setConsumeItem}, ADR-071 track I3) draws
 * an intangible copy, as Paper does: it cannot be picked up again.
 */
@Mixin(value = ProjectileWeaponItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class CrossbowDrawMixin {

    @WrapOperation(
            method = "draw",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileWeaponItem;useAmmo(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Z)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private static ItemStack eris$free(
            ItemStack weapon,
            ItemStack ammo,
            LivingEntity shooter,
            boolean intangible,
            Operation<ItemStack> original) {
        return original.call(
                weapon, ammo, shooter, intangible || ShotMixinSupport.drawsFree(shooter));
    }
}
