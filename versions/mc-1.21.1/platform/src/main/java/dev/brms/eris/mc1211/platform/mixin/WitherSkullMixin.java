// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.WitherSkull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code heal} call of {@code WitherSkull#onHitEntity} (its owner, after a kill).
 * Reason (ADR-043 section 3): the cause {@code WITHER}; the receiver is unchanged.
 */
@Mixin(value = WitherSkull.class, priority = ProtectionMixinPriority.VALUE)
abstract class WitherSkullMixin {

    @ModifyReceiver(
            method = "onHitEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V"),
            require = 1)
    private LivingEntity eris$killCause(LivingEntity receiver, float amount) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, receiver, HealthRegain.Cause.WITHER, false);
        }
        return receiver;
    }
}
