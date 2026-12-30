// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Villager#customServerAiStep}. Reason: the cause {@code VILLAGER_TRADE} of {@code
 * EntityPotionEffectEvent} (ADR-071 track B2), which the game does not carry. Only a note around
 * the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(value = Villager.class, priority = 1000)
abstract class VillagerEffectCauseMixin {
    @WrapOperation(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/npc/Villager;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 1)
    private boolean eris$trade(
            Villager target, MobEffectInstance effect, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect);
        }
        int previous = EffectMixinSupport.begin(Cause.VILLAGER_TRADE);
        try {
            return original.call(target, effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
