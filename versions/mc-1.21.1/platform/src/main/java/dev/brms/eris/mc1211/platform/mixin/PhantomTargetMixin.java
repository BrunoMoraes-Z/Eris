// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Phantom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a phantom picking a player. */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Phantom$PhantomAttackPlayerTargetGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class PhantomTargetMixin {
    /** Target: {@code setTarget} in {@code canUse}. Reason: the closest player. */
    @ModifyReceiver(
            method = "canUse()Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/Phantom;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Phantom eris$swoop(Phantom mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.CLOSEST_PLAYER);
        return mob;
    }
}
