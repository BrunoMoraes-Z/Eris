// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: bees and pandas calling their own. */
@Mixin(
        targets = {
            "net.minecraft.world.entity.animal.Bee$BeeHurtByOtherGoal",
            "net.minecraft.world.entity.animal.Panda$PandaHurtByTargetGoal"
        },
        priority = ProtectionMixinPriority.VALUE)
abstract class AlertOtherTargetMixin {
    /** Target: {@code setTarget} in {@code alertOther}. Reason: one of theirs was attacked. */
    @ModifyReceiver(
            method =
                    "alertOther(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/entity/LivingEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Mob eris$alerted(Mob mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.TARGET_ATTACKED_ENTITY);
        return mob;
    }
}
