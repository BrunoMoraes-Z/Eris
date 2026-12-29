// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.core.dispenser.ProjectileDispenseBehavior;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in the projectile dispense behaviour. Reason: a refused projectile
 * stays in the dispenser. Deliberate difference: Paper 1.21.1 empties the slot all the same. A
 * projectile a handler removed instead of cancelling is spent, as there: keeping it would give a
 * handler that replaces the shot endless ammunition.
 */
@Mixin(value = ProjectileDispenseBehavior.class, priority = 1000)
abstract class ProjectileDispenseRefusalMixin {

    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            Level level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true) ItemStack stack,
            @Cancellable CallbackInfoReturnable<ItemStack> ci) {
        boolean added = original.call(level, entity);
        if (!added
                && PluginSpawnRefusal.refused(entity)
                && !PluginSpawnRefusal.removedOnly(entity)) {
            ci.setReturnValue(stack);
        }
        return added;
    }
}
