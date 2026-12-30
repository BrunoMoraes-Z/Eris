// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalDoubleRef;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ThrownPotion#onHit} and what it calls. Reason: {@code PotionSplashEvent} and
 * {@code LingeringPotionSplashEvent} (ADR-065). The game's own loop still applies the effects, so
 * what mods add to it stays; for an edited splash only the values it reads are answered from the
 * payload.
 */
@Mixin(value = ThrownPotion.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownPotionMixin {

    // The verdict of the splash in progress and the impact a cloud comes from.
    @Unique private ProjectileMixinSupport.Splashed eris$splash;
    @Unique private HitResult eris$ray;
    @Unique private boolean eris$cancelled;
    // The lists a plugin edited for the water bottle in progress (ADR-071).
    @Unique private ProjectileMixinSupport.Water eris$water;

    @Shadow
    private boolean isLingering() {
        throw new AssertionError();
    }

    /**
     * Target: the {@code hasEffects} test of {@code onHit}, which a water bottle never reaches.
     * Reason: a splash is asked here, and a refused one must apply nothing.
     */
    @ModifyExpressionValue(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/alchemy/PotionContents;hasEffects()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$splashes(boolean hasEffects, @Local(argsOnly = true) HitResult ray) {
        eris$splash = null;
        eris$ray = null;
        eris$cancelled = false;
        if (isLingering()) {
            if (ProjectileMixinSupport.lingering() == null) {
                return hasEffects;
            }
            eris$ray = ray;
            // A plugin may give the cloud of an effectless potion some.
            return true;
        }
        ProjectileMixinSupport.Splash hook = ProjectileMixinSupport.splash();
        if (hook == null) {
            return hasEffects;
        }
        ProjectileMixinSupport.Splashed splashed = hook.splash((ThrownPotion) (Object) this, ray);
        if (splashed.cancelled()) {
            eris$cancelled = true;
            return false;
        }
        if (splashed.intensities() == null) {
            return hasEffects;
        }
        eris$splash = splashed;
        return true;
    }

    /**
     * Target: the water branch of {@code onHit}. Reason: {@code WaterBottleSplashEvent} (ADR-071);
     * a refused one does nothing and shows nothing, and the bottle is gone all the same.
     */
    @WrapOperation(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/ThrownPotion;applyWater()V"),
            require = 1)
    private void eris$water(
            ThrownPotion potion, Operation<Void> original, @Local(argsOnly = true) HitResult ray) {
        eris$splash = null;
        eris$ray = null;
        eris$cancelled = false;
        eris$water = null;
        ProjectileMixinSupport.WaterSplashes hook = ProjectileMixinSupport.waterSplashes();
        if (hook == null) {
            original.call(potion);
            return;
        }
        ProjectileMixinSupport.Watered watered = hook.water(potion, ray);
        if (watered.cancelled()) {
            eris$cancelled = true;
            return;
        }
        eris$water = watered.edited();
        try {
            original.call(potion);
        } finally {
            eris$water = null;
        }
    }

    /** Target: who the water reaches. Reason: an edited splash reaches whom the plugins named. */
    @ModifyExpressionValue(
            method = "applyWater",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private List<LivingEntity> eris$wet(List<LivingEntity> around) {
        if (eris$water == null) {
            return around;
        }
        Set<LivingEntity> wanted = new LinkedHashSet<>(eris$water.damage());
        wanted.addAll(eris$water.extinguish());
        return new ArrayList<>(wanted);
    }

    @ModifyExpressionValue(
            method = "applyWater",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/ThrownPotion;distanceToSqr(Lnet/minecraft/world/entity/Entity;)D"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private double eris$reach(double squared) {
        return eris$water == null ? squared : 0.0;
    }

    @WrapOperation(
            method = "applyWater",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;isSensitiveToWater()Z"),
            require = 1)
    private boolean eris$hurts(LivingEntity living, Operation<Boolean> original) {
        return eris$water == null ? original.call(living) : eris$water.damage().contains(living);
    }

    @WrapOperation(
            method = "applyWater",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;isOnFire()Z"),
            require = 1)
    private boolean eris$burns(LivingEntity living, Operation<Boolean> original) {
        return eris$water == null
                ? original.call(living)
                : eris$water.extinguish().contains(living);
    }

    @ModifyExpressionValue(
            method = "applyWater",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private List<Axolotl> eris$axolotls(List<Axolotl> around) {
        if (eris$water == null) {
            return around;
        }
        List<Axolotl> wanted = new ArrayList<>();
        for (LivingEntity living : eris$water.rehydrate()) {
            if (living instanceof Axolotl axolotl) {
                wanted.add(axolotl);
            }
        }
        return wanted;
    }

    /** Target: the particles of the broken potion. Reason: a refused splash shows none. */
    @WrapWithCondition(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private boolean eris$particles(Level level, int type, BlockPos at, int color) {
        boolean cancelled = eris$cancelled;
        eris$cancelled = false;
        eris$splash = null;
        eris$ray = null;
        return !cancelled;
    }

    @WrapWithCondition(
            method = "makeAreaOfEffectCloud",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$leavesCloud(Level level, Entity cloud) {
        HitResult ray = eris$ray;
        ProjectileMixinSupport.Lingering hook = ProjectileMixinSupport.lingering();
        if (ray == null || hook == null) {
            return true;
        }
        ThrownPotion self = (ThrownPotion) (Object) this;
        boolean hadEffects =
                self.getItem()
                        .getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY)
                        .hasEffects();
        ProjectileMixinSupport.Cloud verdict =
                hook.cloud(self, ray, (AreaEffectCloud) cloud, hadEffects);
        eris$cancelled = verdict == ProjectileMixinSupport.Cloud.CANCELLED;
        return verdict == ProjectileMixinSupport.Cloud.ADD;
    }

    @ModifyExpressionValue(
            method = "applySplash",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private List<LivingEntity> eris$around(List<LivingEntity> around) {
        return eris$splash == null ? around : new ArrayList<>(eris$splash.intensities().keySet());
    }

    @ModifyExpressionValue(
            method = "applySplash",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;isAffectedByPotions()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$affected(boolean affected) {
        return eris$splash != null || affected;
    }

    @ModifyExpressionValue(
            method = "applySplash",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/ThrownPotion;distanceToSqr(Lnet/minecraft/world/entity/Entity;)D"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private double eris$distance(double squared) {
        // Anyone a plugin listed counts, however far; the intensity is set below.
        return eris$splash == null ? squared : 0.0;
    }

    /**
     * Target: the iteration over the effects, when the intensity local is final on every branch and
     * not yet captured by the duration lambda.
     */
    @ModifyExpressionValue(
            method = "applySplash",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/lang/Iterable;iterator()Ljava/util/Iterator;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Iterator<?> eris$intensity(
            Iterator<?> effects,
            @Local(ordinal = 1) LocalDoubleRef intensity,
            @Local LivingEntity affected) {
        if (eris$splash != null) {
            // An entity a mod put in the list keeps the game's value.
            Double wanted = eris$splash.intensities().get(affected);
            if (wanted != null) {
                intensity.set(wanted);
            }
        }
        return effects;
    }
}
