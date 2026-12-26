// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.core.dispenser.BoatDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in the boat dispense behaviour. Reason: a refused boat stays in
 * the dispenser, as on Paper.
 */
@Mixin(value = BoatDispenseItemBehavior.class, priority = 1000)
abstract class BoatDispenseRefusalMixin {

    @WrapOperation(
            method = "execute",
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
            @Local(argsOnly = true) ItemStack stack,
            @Cancellable CallbackInfoReturnable<ItemStack> ci) {
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            ci.setReturnValue(stack);
        }
        return added;
    }
}
