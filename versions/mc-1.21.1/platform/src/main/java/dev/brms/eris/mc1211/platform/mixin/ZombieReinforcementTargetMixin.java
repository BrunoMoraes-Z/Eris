// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a reinforcement, targeted before it is in the world. */
@Mixin(value = Zombie.class, priority = ProtectionMixinPriority.VALUE)
abstract class ZombieReinforcementTargetMixin {
    /** Target: {@code setTarget} in {@code hurt}. Reason: the reinforcement joins the fight. */
    @ModifyReceiver(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/Zombie;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private Zombie eris$reinforcement(Zombie mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.REINFORCEMENT_TARGET);
        return mob;
    }
}
