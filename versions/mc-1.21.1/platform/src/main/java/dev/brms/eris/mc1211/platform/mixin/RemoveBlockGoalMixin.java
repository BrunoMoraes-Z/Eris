// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045: a mob stamps a block away, the zombie and the turtle egg ({@code EntityInteractEvent}).
 * A use only, as on Paper.
 */
@Mixin(value = RemoveBlockGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class RemoveBlockGoalMixin {

    @Shadow @Final private Mob removerMob;

    @Shadow private int ticksSinceReachedGoal;

    /**
     * Target: the constant 60 of {@code RemoveBlockGoal#tick}, the ticks a mob stamps before the
     * block goes. Reason: a refusal answers a threshold that is never passed, so neither the block
     * nor the break sound and particles happen.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at = @At(value = "CONSTANT", args = "intValue=60"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$stampAway(int needed, @Local(ordinal = 1) BlockPos pos) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.use();
        if (handler == null || ticksSinceReachedGoal <= needed) {
            return needed;
        }
        return EntityWorldMixinSupport.useRefused(handler, removerMob.level(), removerMob, pos)
                ? Integer.MAX_VALUE
                : needed;
    }
}
