// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 fire: each fire a lightning bolt is about to set fires {@code BlockIgniteEvent}. The
 * method has two placement sites (the strike position and the positions around it), hooked one by
 * one so that {@code require} holds for both.
 */
@Mixin(value = LightningBolt.class, priority = ProtectionMixinPriority.VALUE)
abstract class LightningBoltFireMixin {

    /**
     * Target: the first {@code canSurvive} of {@code LightningBolt#spawnFire} (the strike
     * position). Reason: a refusal answers "cannot survive", so no fire is placed.
     */
    @ModifyExpressionValue(
            method = "spawnFire(I)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$strike(boolean survives, @Local(ordinal = 0) BlockPos pos) {
        return eris$allowed(survives, pos);
    }

    /**
     * Target: the second {@code canSurvive} of {@code LightningBolt#spawnFire} (the positions
     * around the strike). Reason: as above.
     */
    @ModifyExpressionValue(
            method = "spawnFire(I)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z",
                            ordinal = 1),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$around(boolean survives, @Local(ordinal = 1) BlockPos pos) {
        return eris$allowed(survives, pos);
    }

    @Unique
    private boolean eris$allowed(boolean survives, BlockPos pos) {
        FireMixinSupport.Handler handler = FireMixinSupport.ignite();
        if (handler == null || !survives) {
            return survives;
        }
        LightningBolt self = (LightningBolt) (Object) this;
        ServerLevel level = FireMixinSupport.serverLevel(self.level());
        return level == null
                || !handler.igniteRefused(level, pos, BlockIgnite.Cause.LIGHTNING, null, self);
    }
}
