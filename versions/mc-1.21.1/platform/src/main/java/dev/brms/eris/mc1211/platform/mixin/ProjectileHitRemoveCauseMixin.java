// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Target: {@code
 * Projectile#hitTargetOrDeflectSelf}, through which every projectile's {@code onHit} runs. Reason:
 * a projectile discarded while it hits was discarded by the hit. Runs on a hit only.
 */
@Mixin(value = Projectile.class, priority = ProtectionMixinPriority.VALUE)
abstract class ProjectileHitRemoveCauseMixin {

    @WrapMethod(method = "hitTargetOrDeflectSelf", require = 1)
    private ProjectileDeflection eris$hit(HitResult hit, Operation<ProjectileDeflection> original) {
        Object[] outer = EntityLifeSupport.note((Entity) (Object) this, EntityDiscard.Cause.HIT);
        try {
            return original.call(hit);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
