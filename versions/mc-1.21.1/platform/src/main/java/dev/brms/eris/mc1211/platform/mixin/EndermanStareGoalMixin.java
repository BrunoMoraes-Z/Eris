// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.monster.EnderMan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 E2: {@code EndermanEscapeEvent} of an enderman that is stared at from close by. */
@Mixin(
        targets = "net.minecraft.world.entity.monster.EnderMan$EndermanLookForPlayerGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class EndermanStareGoalMixin {

    /** Target: the {@code teleport} call of the goal's tick. */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/EnderMan;teleport()Z"),
            require = 1)
    private boolean eris$escape(EnderMan self, Operation<Boolean> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.escape();
        if (handler != null && !handler.escape(self, MobMovementMixinSupport.Escape.STARE)) {
            return false;
        }
        return original.call(self);
    }
}
