// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the effects {@code ServerPlayer#restoreFrom} copies onto the new player object. Reason:
 * that copy is not a change of effects and raises no {@code EntityPotionEffectEvent} on Paper,
 * which keeps one object (ADR-071 track B2).
 */
@Mixin(value = ServerPlayer.class, priority = 1000)
abstract class ServerPlayerEffectCopyMixin {

    @WrapOperation(
            method = "restoreFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 1)
    private boolean eris$copy(
            ServerPlayer player, MobEffectInstance effect, Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(player, effect);
        }
        boolean previous = EffectMixinSupport.silent();
        EffectMixinSupport.silent(true);
        try {
            return original.call(player, effect);
        } finally {
            EffectMixinSupport.silent(previous);
        }
    }
}
