// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Illusioner$IllusionerBlindnessSpellGoal#performSpellCasting}. Reason: the cause
 * {@code ATTACK} of {@code EntityPotionEffectEvent} (ADR-071 track B2). Only a note around the
 * game's own call.
 */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Illusioner$IllusionerBlindnessSpellGoal",
        priority = 1000)
abstract class IllusionerBlindnessEffectCauseMixin {
    @WrapOperation(
            method = "performSpellCasting",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$blind(
            LivingEntity target,
            MobEffectInstance effect,
            Entity source,
            Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect, source);
        }
        int previous = EffectMixinSupport.begin(Cause.ATTACK);
        try {
            return original.call(target, effect, source);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
