// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EventHooks#onProjectileImpact}, which every vanilla projectile and every mod that
 * follows NeoForge asks before it acts on what it hit. Reason: {@code ProjectileHitEvent}
 * (ADR-065), decided after every listener of the event.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class ProjectileImpactEventMixin {

    @ModifyReturnValue(method = "onProjectileImpact", at = @At("RETURN"), require = 1)
    private static boolean eris$hit(
            boolean cancelled,
            @Local(argsOnly = true) Projectile projectile,
            @Local(argsOnly = true) HitResult ray) {
        ProjectileMixinSupport.Hit hook = ProjectileMixinSupport.hit();
        if (hook == null || projectile.level().isClientSide()) {
            return cancelled;
        }
        return hook.impact(projectile, ray, cancelled);
    }
}
