// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the two {@code addEffect} calls of {@code BeaconBlockEntity#applyEffects}, the first of
 * the primary effect and the second of the secondary one. Reason: {@code BeaconEffectEvent}
 * (ADR-071 track E6), asked per player before the effect is added, and the cause {@code BEACON} of
 * {@code EntityPotionEffectEvent} (track B2), which the game does not carry. The two have their own
 * switches; with neither listened to the call goes out as it is.
 */
@Mixin(value = BeaconBlockEntity.class, priority = 1000)
abstract class BeaconEffectCauseMixin {
    @WrapOperation(
            method = "applyEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z",
                            ordinal = 0),
            require = 1)
    private static boolean eris$primary(
            Player target,
            MobEffectInstance effect,
            Operation<Boolean> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos) {
        return eris$give(level, pos, target, effect, true, original);
    }

    @WrapOperation(
            method = "applyEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z",
                            ordinal = 1),
            require = 1)
    private static boolean eris$secondary(
            Player target,
            MobEffectInstance effect,
            Operation<Boolean> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos) {
        return eris$give(level, pos, target, effect, false, original);
    }

    @Unique
    private static boolean eris$give(
            Level level,
            BlockPos pos,
            Player target,
            MobEffectInstance effect,
            boolean primary,
            Operation<Boolean> original) {
        MobEffectInstance given = effect;
        BeaconMixinSupport.Effect handler = BeaconMixinSupport.effect();
        if (handler != null
                && level instanceof ServerLevel server
                && target instanceof ServerPlayer player) {
            given = handler.give(server, pos, player, effect, primary);
            if (given == null) {
                return false;
            }
        }
        if (!EffectMixinSupport.noting()) {
            return original.call(target, given);
        }
        int previous = EffectMixinSupport.begin(Cause.BEACON);
        try {
            return original.call(target, given);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
