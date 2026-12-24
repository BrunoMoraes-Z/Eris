// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: a painting, item frame, leash knot or a mod's block-attached entity about to break
 * ({@code HangingBreakEvent} and its by-entity form). {@code push} is left alone: Paper removed the
 * behaviour, the game's own code does not reach it, and a mod that calls it breaks the entity
 * without an event.
 */
@Mixin(value = BlockAttachedEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BlockAttachedEntityMixin {

    /**
     * Target: the {@code isRemoved} test of {@code hurt}, after the invulnerability test. Reason:
     * answering "already removed" keeps the entity while {@code hurt} still returns true, so the
     * attack of a refused click does not go on to hit it a second time.
     */
    @ModifyExpressionValue(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/BlockAttachedEntity;isRemoved()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$hangingHurt(boolean removed, @Local(argsOnly = true) DamageSource source) {
        HangingMixinSupport.Break handler = HangingMixinSupport.breaking();
        if (handler == null || removed) {
            return removed;
        }
        // The direct entity for direct damage, otherwise the responsible one, as Paper.
        Entity remover =
                !source.isDirect() && source.getEntity() != null
                        ? source.getEntity()
                        : source.getDirectEntity();
        HangingBreak.Cause cause =
                source.is(DamageTypeTags.IS_EXPLOSION)
                        ? HangingBreak.Cause.EXPLOSION
                        : remover != null ? HangingBreak.Cause.ENTITY : HangingBreak.Cause.DEFAULT;
        return HangingMixinSupport.breakRefused(
                handler, (BlockAttachedEntity) (Object) this, cause, remover);
    }

    /**
     * Target: the {@code survives} test of the periodic check in {@code tick}. Reason: answering
     * "still holds" keeps the entity until the next check.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/BlockAttachedEntity;survives()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$hangingUnsupported(boolean survives) {
        HangingMixinSupport.Break handler = HangingMixinSupport.breaking();
        if (handler == null || survives) {
            return survives;
        }
        BlockAttachedEntity self = (BlockAttachedEntity) (Object) this;
        HangingBreak.Cause cause =
                self.level().getBlockState(self.blockPosition()).isAir()
                        ? HangingBreak.Cause.PHYSICS
                        : HangingBreak.Cause.OBSTRUCTION;
        return HangingMixinSupport.breakRefused(handler, self, cause, null);
    }

    /**
     * Target: the length test of {@code move} (pistons and the like). Reason: a length of zero is
     * the game's own "did not move".
     */
    @ModifyExpressionValue(
            method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;lengthSqr()D"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private double eris$hangingMoved(double length) {
        HangingMixinSupport.Break handler = HangingMixinSupport.breaking();
        if (handler == null || !(length > 0.0)) {
            return length;
        }
        return HangingMixinSupport.breakRefused(
                        handler,
                        (BlockAttachedEntity) (Object) this,
                        HangingBreak.Cause.PHYSICS,
                        null)
                ? 0.0
                : length;
    }
}
