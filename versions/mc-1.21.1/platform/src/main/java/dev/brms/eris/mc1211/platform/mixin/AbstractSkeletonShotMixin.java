// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code AbstractSkeleton#performRangedAttack}, which builds and adds its arrow itself.
 * Reason: {@code EntityShootBowEvent} (ADR-065). The question is asked at the shot sound, which
 * comes before the arrow is added, so that a refused shot is silent as on Paper.
 */
@Mixin(value = AbstractSkeleton.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractSkeletonShotMixin {

    @WrapWithCondition(
            method = "performRangedAttack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/AbstractSkeleton;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"),
            require = 1)
    private boolean eris$shot(
            AbstractSkeleton shooter,
            SoundEvent sound,
            float volume,
            float pitch,
            @Local(ordinal = 0) ItemStack weapon,
            @Local(ordinal = 1) ItemStack ammo,
            @Local AbstractArrow arrow,
            @Share("verdict") LocalRef<ProjectileMixinSupport.Shot> verdict) {
        ProjectileMixinSupport.Bow hook = ProjectileMixinSupport.bow();
        if (hook == null) {
            return true;
        }
        LivingEntity self = shooter;
        InteractionHand hand =
                self.getMainHandItem() == weapon
                        ? InteractionHand.MAIN_HAND
                        : InteractionHand.OFF_HAND;
        verdict.set(hook.shoot(self, weapon, ammo, arrow, hand, 0.8F));
        return verdict.get() != ProjectileMixinSupport.Shot.REFUSED;
    }

    @WrapWithCondition(
            method = "performRangedAttack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$added(
            Level level,
            Entity arrow,
            @Share("verdict") LocalRef<ProjectileMixinSupport.Shot> verdict) {
        return verdict.get() == null || verdict.get() == ProjectileMixinSupport.Shot.GO;
    }
}
