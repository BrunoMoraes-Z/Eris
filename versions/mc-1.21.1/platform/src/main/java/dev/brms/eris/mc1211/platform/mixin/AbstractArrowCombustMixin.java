// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 combust: notes the arrow; changes nothing. */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractArrowCombustMixin {

    /**
     * Target: {@code igniteForSeconds} in {@code AbstractArrow#onHitEntity}. Reason: notes a
     * burning arrow.
     */
    @ModifyReceiver(
            method = "onHitEntity(Lnet/minecraft/world/phys/EntityHitResult;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"),
            require = 1)
    private Entity eris$combuster(Entity victim, float seconds) {
        EntityStateMixinSupport.note(
                victim, EntityStateMixinSupport.Fire.ENTITY, null, (Entity) (Object) this);
        return victim;
    }
}
