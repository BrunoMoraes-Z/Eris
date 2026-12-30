// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ElderGuardian#customServerAiStep}. Reason: the cause {@code ATTACK} of {@code
 * EntityPotionEffectEvent} (ADR-071 track B2), which the game does not carry. Only a note around
 * the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(value = ElderGuardian.class, priority = 1000)
abstract class ElderGuardianEffectCauseMixin {
    @WrapOperation(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/effect/MobEffectUtil;addEffectToPlayersAround(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;DLnet/minecraft/world/effect/MobEffectInstance;I)Ljava/util/List;"),
            require = 1)
    private List<ServerPlayer> eris$fatigue(
            ServerLevel level,
            Entity source,
            Vec3 position,
            double radius,
            MobEffectInstance effect,
            int duration,
            Operation<List<ServerPlayer>> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(level, source, position, radius, effect, duration);
        }
        int previous = EffectMixinSupport.beginForAll(Cause.ATTACK);
        try {
            return original.call(level, source, position, radius, effect, duration);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
