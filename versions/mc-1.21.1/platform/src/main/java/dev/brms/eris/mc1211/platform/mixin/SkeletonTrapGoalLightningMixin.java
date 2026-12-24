// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.horse.SkeletonTrapGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 lightning: notes the cause {@code TRAP}; changes nothing. */
@Mixin(value = SkeletonTrapGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class SkeletonTrapGoalLightningMixin {

    /**
     * Target: {@code addFreshEntity} in the task of {@code SkeletonTrapGoal#tick} (a lambda, the
     * same name in the development and in the installed server jar of 21.1.268). Reason: the bolt
     * of a sprung skeleton horse trap.
     */
    @ModifyReceiver(
            method = "lambda$tick$0(Lnet/minecraft/server/level/ServerLevel;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private ServerLevel eris$cause(ServerLevel level, Entity entity) {
        if (LightningMixinSupport.active()) {
            LightningMixinSupport.note(entity, LightningStrike.Cause.TRAP);
        }
        return level;
    }
}
