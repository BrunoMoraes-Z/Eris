// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a golem bumping into a monster. */
@Mixin(value = IronGolem.class, priority = ProtectionMixinPriority.VALUE)
abstract class IronGolemTargetMixin {
    /** Target: {@code setTarget} in {@code doPush}. Reason: a collision. */
    @ModifyReceiver(
            method = "doPush(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/IronGolem;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private IronGolem eris$collision(IronGolem mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.COLLISION);
        return mob;
    }
}
