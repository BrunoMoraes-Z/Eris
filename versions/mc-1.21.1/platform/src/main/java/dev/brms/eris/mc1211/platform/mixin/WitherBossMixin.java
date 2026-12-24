// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: the two {@code heal} calls of {@code WitherBoss#customServerAiStep}, the charge first.
 * Reason (ADR-043 section 3): the causes {@code WITHER_SPAWN} and {@code REGEN}; the receiver is
 * unchanged.
 */
@Mixin(value = WitherBoss.class, priority = ProtectionMixinPriority.VALUE)
abstract class WitherBossMixin {

    @ModifyReceiver(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/boss/wither/WitherBoss;heal(F)V",
                            ordinal = 0),
            require = 1)
    private WitherBoss eris$chargeCause(WitherBoss receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(
                    hook, receiver, HealthRegain.Cause.WITHER_SPAWN, false);
        }
        return receiver;
    }

    @ModifyReceiver(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/boss/wither/WitherBoss;heal(F)V",
                            ordinal = 1),
            require = 1)
    private WitherBoss eris$regenerationCause(WitherBoss receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.REGEN, false);
        }
        return receiver;
    }
}
