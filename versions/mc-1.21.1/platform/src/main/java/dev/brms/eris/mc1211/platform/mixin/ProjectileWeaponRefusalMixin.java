// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.AmmoRefund;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ProjectileWeaponItem}, the shot of bows and crossbows, a mod's included. Reason: a
 * refused projectile ({@code ProjectileLaunchEvent}) must not cost the ammunition, which the game
 * takes before, nor the durability, which it takes after. Like Paper the shot ends there.
 */
@Mixin(value = ProjectileWeaponItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class ProjectileWeaponRefusalMixin {

    /** Target: the {@code isEmpty} test of the ammunition that opens {@code draw}. */
    @ModifyExpressionValue(
            method = "draw",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$drawn(
            boolean empty,
            @Local(argsOnly = true, ordinal = 1) ItemStack ammo,
            @Local(argsOnly = true) LivingEntity shooter) {
        if (PluginSpawnRefusal.armed() && !empty) {
            AmmoRefund.drawn(ammo, shooter);
        }
        return empty;
    }

    @WrapOperation(
            method = "shoot",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            ServerLevel level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true, ordinal = 0) LivingEntity shooter,
            @Local(argsOnly = true) ItemStack weapon,
            @Local(argsOnly = true) List<ItemStack> shot,
            @Local(ordinal = 1) ItemStack ammo,
            @Share("launched") LocalBooleanRef launched,
            @Cancellable CallbackInfo ci) {
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            AmmoRefund.refused(shooter, weapon, shot, ammo, launched.get());
            ci.cancel();
        } else {
            launched.set(true);
        }
        return added;
    }
}
