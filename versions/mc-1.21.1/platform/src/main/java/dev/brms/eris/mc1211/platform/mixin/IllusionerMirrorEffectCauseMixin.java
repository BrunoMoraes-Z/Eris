// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.monster.Illusioner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Illusioner$IllusionerMirrorSpellGoal#performSpellCasting}. Reason: the cause
 * {@code ILLUSION} of {@code EntityPotionEffectEvent} (ADR-071 track B2). Only a note around the
 * game's own call.
 */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Illusioner$IllusionerMirrorSpellGoal",
        priority = 1000)
abstract class IllusionerMirrorEffectCauseMixin {
    @WrapOperation(
            method = "performSpellCasting",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/Illusioner;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 1)
    private boolean eris$mirror(
            Illusioner target, MobEffectInstance effect, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect);
        }
        int previous = EffectMixinSupport.begin(Cause.ILLUSION);
        try {
            return original.call(target, effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
