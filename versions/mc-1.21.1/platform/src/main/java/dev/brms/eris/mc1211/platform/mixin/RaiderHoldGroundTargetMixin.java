// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.raid.Raider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a raider leading the others. */
@Mixin(
        targets = "net.minecraft.world.entity.raid.Raider$HoldGroundAttackGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class RaiderHoldGroundTargetMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: the leader shouts. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/raid/Raider;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Raider eris$lead(Raider mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.FOLLOW_LEADER);
        return mob;
    }

    /** Target: {@code setTarget} in {@code stop}. Reason: they follow the leader. */
    @ModifyReceiver(
            method = "stop()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/raid/Raider;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Raider eris$charge(Raider mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.FOLLOW_LEADER);
        return mob;
    }
}
