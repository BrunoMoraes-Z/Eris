// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: an attacked mob and the ones it calls. */
@Mixin(value = HurtByTargetGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class HurtByTargetGoalMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: it was attacked. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$hurtBy(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.TARGET_ATTACKED_ENTITY);
        return mob;
    }

    /** Target: {@code setTarget} in {@code alertOther}. Reason: a neighbour was attacked. */
    @ModifyReceiver(
            method =
                    "alertOther(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/entity/LivingEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$nearby(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.TARGET_ATTACKED_NEARBY_ENTITY);
        return mob;
    }
}
