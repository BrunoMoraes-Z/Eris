// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: defending the owner. */
@Mixin(
        value = OwnerHurtByTargetGoal.class,
        targets =
                "net.minecraft.world.entity.animal.horse.TraderLlama$TraderLlamaDefendWanderingTraderGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class OwnerDefendTargetMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: the owner was attacked. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$defendOwner(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.TARGET_ATTACKED_OWNER);
        return mob;
    }
}
