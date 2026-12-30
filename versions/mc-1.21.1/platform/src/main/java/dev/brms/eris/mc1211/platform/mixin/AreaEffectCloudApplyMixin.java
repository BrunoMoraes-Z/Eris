// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the box search and the {@code addEffect} of {@code AreaEffectCloud#tick}. Reason: {@code
 * AreaEffectCloudApplyEvent} and the cause {@code AREA_EFFECT_CLOUD} (ADR-071 track B2). While a
 * plugin listens the game's own filters run first, the plugin is asked once about what passes, and
 * the game then works on the answer. With no subscriber the search and the call go out as they are.
 */
@Mixin(value = AreaEffectCloud.class, priority = 1000)
abstract class AreaEffectCloudApplyMixin {

    @Shadow @Final private Map<Entity, Integer> victims;

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1)
    @SuppressWarnings("deprecation") // the test the game itself runs in this loop
    private List<LivingEntity> eris$apply(
            Level level,
            Class<LivingEntity> type,
            AABB box,
            Operation<List<LivingEntity>> original,
            @Local List<MobEffectInstance> effects) {
        List<LivingEntity> found = original.call(level, type, box);
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        if (handler == null || found.isEmpty() || !handler.hearsClouds()) {
            return found;
        }
        AreaEffectCloud self = (AreaEffectCloud) (Object) this;
        float radius = self.getRadius();
        List<LivingEntity> targets = new ArrayList<>();
        for (LivingEntity entity : found) {
            if (victims.containsKey(entity) || !entity.isAffectedByPotions()) {
                continue;
            }
            double x = entity.getX() - self.getX();
            double z = entity.getZ() - self.getZ();
            if (x * x + z * z <= radius * radius
                    && effects.stream().anyMatch(entity::canBeAffected)) {
                targets.add(entity);
            }
        }
        return handler.cloud(self, targets);
    }

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$cause(
            LivingEntity target,
            MobEffectInstance effect,
            Entity source,
            Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect, source);
        }
        int previous = EffectMixinSupport.begin(Cause.AREA_EFFECT_CLOUD);
        try {
            return original.call(target, effect, source);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
