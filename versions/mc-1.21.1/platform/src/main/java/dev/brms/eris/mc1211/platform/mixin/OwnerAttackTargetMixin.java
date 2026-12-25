// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: joining the owner's attack. */
@Mixin(value = OwnerHurtTargetGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class OwnerAttackTargetMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: the owner attacked it. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$ownerAttacks(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.OWNER_ATTACKED_TARGET);
        return mob;
    }
}
