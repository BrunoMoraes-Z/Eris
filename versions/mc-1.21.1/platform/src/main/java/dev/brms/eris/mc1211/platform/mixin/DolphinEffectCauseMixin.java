// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code start} and {@code tick} of the dolphin's swim goal. Reason: the cause {@code
 * DOLPHIN} of {@code EntityPotionEffectEvent} (ADR-071 track B2). Only a note around the call.
 */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Dolphin$DolphinSwimWithPlayerGoal",
        priority = 1000)
abstract class DolphinEffectCauseMixin {
    @WrapOperation(
            method = {"start", "tick"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 2)
    private boolean eris$grace(
            Player target, MobEffectInstance effect, Entity source, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect, source);
        }
        int previous = EffectMixinSupport.begin(Cause.DOLPHIN);
        try {
            return original.call(target, effect, source);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
