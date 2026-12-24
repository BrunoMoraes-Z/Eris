// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code heal} call of {@code RegenerationMobEffect#applyEffectTick}. Reason (ADR-043
 * section 3): the cause {@code MAGIC_REGEN}; the receiver is unchanged.
 */
@Mixin(
        targets = "net.minecraft.world.effect.RegenerationMobEffect",
        priority = ProtectionMixinPriority.VALUE)
abstract class RegenerationMobEffectMixin {

    @ModifyReceiver(
            method = "applyEffectTick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V"),
            require = 1)
    private LivingEntity eris$regenerationCause(LivingEntity receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(
                    hook, receiver, HealthRegain.Cause.MAGIC_REGEN, false);
        }
        return receiver;
    }
}
