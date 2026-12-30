// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code BeaconBlockEntity#applyEffects}. Reason: the cause {@code BEACON} of {@code
 * EntityPotionEffectEvent} (ADR-071 track B2), which the game does not carry. Only a note around
 * the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(value = BeaconBlockEntity.class, priority = 1000)
abstract class BeaconEffectCauseMixin {
    @WrapOperation(
            method = "applyEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 2)
    private static boolean eris$beacon(
            Player target, MobEffectInstance effect, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect);
        }
        int previous = EffectMixinSupport.begin(Cause.BEACON);
        try {
            return original.call(target, effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
