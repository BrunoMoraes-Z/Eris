// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 zap of a villager ({@code EntityZapEvent}). */
@Mixin(value = Villager.class, priority = ProtectionMixinPriority.VALUE)
abstract class VillagerZapMixin {

    /**
     * Target: {@code EventHooks#onLivingConvert} in {@code Villager#thunderHit}. Reason: decides
     * the zap before the replacement is added; a refusal also keeps mods' {@code Post} event back.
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
     * Target: {@code addFreshEntityWithPassengers} in {@code Villager#thunderHit}. Reason: a
     * refused zap adds no witch.
     */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"),
            require = 1)
    private boolean eris$add(
            ServerLevel level, Entity replacement, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /**
     * Target: {@code releaseAllPois} in {@code Villager#thunderHit}. Reason: a refused zap keeps
     * the villager's bed and work station.
     */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/npc/Villager;releaseAllPois()V"),
            require = 1)
    private boolean eris$pois(Villager self, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: {@code discard} in {@code Villager#thunderHit}. Reason: a refused zap keeps it. */
    @WrapWithCondition(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/npc/Villager;discard()V"),
            require = 1)
    private boolean eris$keep(Villager self, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
