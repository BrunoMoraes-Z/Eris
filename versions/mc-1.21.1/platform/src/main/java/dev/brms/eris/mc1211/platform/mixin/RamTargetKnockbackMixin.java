// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.RamTarget;
import net.minecraft.world.entity.animal.goat.Goat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Target: the knockback of a goat's ram. Reason (ADR-071 B3): its cause and attacker. */
@Mixin(value = RamTarget.class, priority = ProtectionMixinPriority.VALUE)
abstract class RamTargetKnockbackMixin {

    @ModifyReceiver(
            method =
                    "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/goat/Goat;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"),
            require = 1)
    private LivingEntity eris$ramCause(
            LivingEntity target,
            double strength,
            double x,
            double z,
            @Local(argsOnly = true) Goat goat) {
        BlastMixinSupport.note(target, Knockback.Cause.ENTITY_ATTACK, goat);
        return target;
    }
}
