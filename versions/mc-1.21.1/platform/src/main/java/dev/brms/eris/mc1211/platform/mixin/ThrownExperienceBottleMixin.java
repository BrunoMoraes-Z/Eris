// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ThrownExperienceBottle#onHit}. Reason: {@code ExpBottleEvent} (ADR-071), which
 * decides the experience and whether the bottle shows it broke. The game shows that before it rolls
 * the amount, so while a plugin listens the effect is held back until the answer is known.
 */
@Mixin(value = ThrownExperienceBottle.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownExperienceBottleMixin {

    @WrapOperation(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private void eris$effect(
            Level level,
            int type,
            BlockPos at,
            int color,
            Operation<Void> original,
            @Share("effect") LocalRef<Runnable> effect) {
        if (ProjectileMixinSupport.expBottles() == null) {
            original.call(level, type, at, color);
        } else {
            effect.set(() -> original.call(level, type, at, color));
        }
    }

    @WrapOperation(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"),
            require = 1)
    private void eris$experience(
            ServerLevel level,
            Vec3 at,
            int amount,
            Operation<Void> original,
            @Local(argsOnly = true) HitResult ray,
            @Share("effect") LocalRef<Runnable> effect) {
        Runnable shown = effect.get();
        ProjectileMixinSupport.ExpBottles hook = ProjectileMixinSupport.expBottles();
        if (hook == null) {
            if (shown != null) {
                shown.run();
            }
            original.call(level, at, amount);
            return;
        }
        ProjectileMixinSupport.Bottle verdict =
                hook.broke((ThrownExperienceBottle) (Object) this, ray, amount);
        if (verdict.cancelled()) {
            return;
        }
        if (shown != null && verdict.effect()) {
            shown.run();
        }
        original.call(level, at, verdict.amount());
    }
}
