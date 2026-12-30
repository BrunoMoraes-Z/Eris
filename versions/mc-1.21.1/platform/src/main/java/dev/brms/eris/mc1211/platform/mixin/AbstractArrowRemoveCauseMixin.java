// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Targets: the despawn and the pickup of
 * an arrow (a hit is noted by ProjectileHitRemoveCauseMixin). Runs only when the game discards; a
 * no-op without plugins.
 */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractArrowRemoveCauseMixin {

    @WrapOperation(
            method = "tickDespawn()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/AbstractArrow;discard()V"),
            require = 1)
    private void eris$cause0(AbstractArrow entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.DESPAWN);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/AbstractArrow;discard()V"),
            require = 1)
    private void eris$cause1(AbstractArrow entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.PICKUP);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
