// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: keeping and forgetting a target. */
@Mixin(value = TargetGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class TargetGoalMixin {
    /**
     * Target: {@code setTarget} in {@code canContinueToUse}. Reason: the goal restores a target.
     */
    @ModifyReceiver(
            method = "canContinueToUse()Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$keep(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.CLOSEST_ENTITY);
        return mob;
    }

    /** Target: {@code setTarget} in {@code stop}. Reason: the goal gives up, also on a dead one. */
    @ModifyReceiver(
            method = "stop()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$forget(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.FORGOT_TARGET);
        return mob;
    }
}
