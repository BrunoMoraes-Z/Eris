// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Vex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a vex copying its owner. */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Vex$VexCopyOwnerTargetGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class VexCopyOwnerTargetMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: it takes its owner's target. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/Vex;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Vex eris$copyOwner(Vex mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.OWNER_ATTACKED_TARGET);
        return mob;
    }
}
