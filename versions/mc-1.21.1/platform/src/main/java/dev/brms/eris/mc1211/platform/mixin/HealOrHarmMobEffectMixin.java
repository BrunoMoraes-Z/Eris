// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: both {@code heal} calls of {@code HealOrHarmMobEffect} (over time and instant). Reason
 * (ADR-043 section 3): the cause {@code MAGIC}; the receiver is unchanged.
 */
@Mixin(
        targets = "net.minecraft.world.effect.HealOrHarmMobEffect",
        priority = ProtectionMixinPriority.VALUE)
abstract class HealOrHarmMobEffectMixin {

    @ModifyReceiver(
            method = "applyEffectTick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V"),
            require = 1)
    private LivingEntity eris$appliedCause(LivingEntity receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.MAGIC, false);
        }
        return receiver;
    }

    @ModifyReceiver(
            method = "applyInstantenousEffect",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V"),
            require = 1)
    private LivingEntity eris$instantCause(LivingEntity receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.MAGIC, false);
        }
        return receiver;
    }
}
