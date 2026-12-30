// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ravager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: a ravager's strong knockback. */
@Mixin(value = Ravager.class, priority = ProtectionMixinPriority.VALUE)
abstract class RavagerPushMixin {

    /**
     * Target: the {@code push} of {@code Ravager#strongKnockback}. Reason (ADR-071 B3): {@code
     * EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "strongKnockback",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;push(DDD)V"),
            require = 1)
    private boolean eris$roar(Entity target, double x, double y, double z) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null
                || BlastMixinSupport.attackPush(handler, target, (Entity) (Object) this, x, y, z);
    }
}
