// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in {@code FireworkRocketItem#useOn}. Reason: a refused rocket
 * stays in the hand and the use answers {@code PASS}, as Paper does.
 */
@Mixin(value = FireworkRocketItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireworkPlaceRefusalMixin {

    @WrapOperation(
            method = "useOn",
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
            @Local(argsOnly = true) UseOnContext context,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            PluginSpawnRefusal.resync(context.getPlayer());
            ci.setReturnValue(InteractionResult.PASS);
        }
        return added;
    }
}
