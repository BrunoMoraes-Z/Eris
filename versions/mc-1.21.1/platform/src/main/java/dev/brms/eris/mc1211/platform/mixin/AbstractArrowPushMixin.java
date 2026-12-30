// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: an arrow's punch. */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractArrowPushMixin {

    /**
     * Target: the {@code push} of {@code AbstractArrow#doKnockback}. Reason (ADR-071 B3): {@code
     * EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "doKnockback",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;push(DDD)V"),
            require = 1)
    private boolean eris$punch(LivingEntity target, double x, double y, double z) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null
                || BlastMixinSupport.attackPush(handler, target, (Entity) (Object) this, x, y, z);
    }
}
