// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Axolotl#applySupportingEffects}. Reason: the cause {@code AXOLOTL} of {@code
 * EntityPotionEffectEvent} (ADR-071 track B2), which the game does not carry. Only a note around
 * the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(value = Axolotl.class, priority = 1000)
abstract class AxolotlEffectCauseMixin {
    @WrapOperation(
            method = "applySupportingEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$support(
            Player target, MobEffectInstance effect, Entity source, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect, source);
        }
        int previous = EffectMixinSupport.begin(Cause.AXOLOTL);
        try {
            return original.call(target, effect, source);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }

    @WrapOperation(
            method = "applySupportingEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;removeEffect(Lnet/minecraft/core/Holder;)Z"),
            require = 1)
    private boolean eris$relieve(
            Player target, Holder<MobEffect> effect, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect);
        }
        int previous = EffectMixinSupport.begin(Cause.AXOLOTL);
        try {
            return original.call(target, effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
