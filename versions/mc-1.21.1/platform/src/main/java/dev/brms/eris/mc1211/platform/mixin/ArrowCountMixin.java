// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Target: the argument of {@code LivingEntity#setArrowCount}. Reason: {@code
 * ArrowBodyCountChangeEvent} (ADR-071 track I3). A refusal writes the current count again, which
 * the entity data ignores. Nothing is allocated without a listener.
 */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ArrowCountMixin {

    @ModifyVariable(method = "setArrowCount", at = @At("HEAD"), argsOnly = true, require = 1)
    private int eris$count(int count) {
        ShotMixinSupport.Handler hook = ShotMixinSupport.arrows();
        return hook == null ? count : hook.arrows((LivingEntity) (Object) this, count);
    }
}
