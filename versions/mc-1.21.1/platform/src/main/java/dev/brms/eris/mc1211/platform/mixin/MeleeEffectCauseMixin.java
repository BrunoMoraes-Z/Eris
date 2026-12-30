// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.monster.CaveSpider;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.WitherSkeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the hits of bees, cave spiders, husks and wither skeletons. Reason: the cause {@code
 * ATTACK} of {@code EntityPotionEffectEvent} (ADR-071 track B2), which the game does not carry.
 * Only a note around the game's own call; with no subscriber the call goes out as it is.
 */
@Mixin(
        value = {Bee.class, CaveSpider.class, Husk.class, WitherSkeleton.class},
        priority = 1000)
abstract class MeleeEffectCauseMixin {
    @WrapOperation(
            method = "doHurtTarget",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$attack(
            LivingEntity target,
            MobEffectInstance effect,
            Entity source,
            Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect, source);
        }
        int previous = EffectMixinSupport.begin(Cause.ATTACK);
        try {
            return original.call(target, effect, source);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}
