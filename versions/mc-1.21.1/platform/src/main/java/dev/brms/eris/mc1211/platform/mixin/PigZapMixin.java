// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 zap of a pig ({@code PigZapEvent}). */
@Mixin(value = Pig.class, priority = ProtectionMixinPriority.VALUE)
abstract class PigZapMixin {

    /**
     * Target: {@code EventHooks#onLivingConvert} in {@code Pig#thunderHit}. Reason: decides the zap
     * before the replacement is added; a refusal also keeps mods' {@code Post} event back.
     */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onLivingConvert(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private boolean eris$zap(
            LivingEntity original,
            LivingEntity replacement,
            @Local(argsOnly = true) LightningBolt bolt,
            @Share("refused") LocalBooleanRef refused) {
        EntityStateMixinSupport.Conversion handler = EntityStateMixinSupport.conversion();
        if (handler != null && !handler.allowsZap(original, replacement, bolt)) {
            refused.set(true);
            return false;
        }
        return true;
    }

    /**
     * Target: {@code addFreshEntity} in {@code Pig#thunderHit}. Reason: a refused zap adds no
     * piglin. The call returns a value, so it is an operation wrap.
     */
    @WrapOperation(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$add(
            ServerLevel level,
            Entity replacement,
            Operation<Boolean> original,
            @Share("refused") LocalBooleanRef refused) {
        return !refused.get() && original.call(level, replacement);
    }

    /** Target: {@code discard} in {@code Pig#thunderHit}. Reason: a refused zap keeps it. */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/animal/Pig;discard()V"),
            require = 1)
    private boolean eris$keep(Pig self, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
