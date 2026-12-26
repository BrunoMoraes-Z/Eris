// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.EatBlockGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a sheep eats grass ({@code EntityChangeBlockEvent}). */
@Mixin(value = EatBlockGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class EatBlockGoalMixin {

    @Shadow @Final private Mob mob;

    @Shadow @Final private Level level;

    /**
     * Target: the first {@code canEntityGrief} call of {@code EatBlockGoal#tick}, the grass plant.
     * Reason: a refusal keeps the plant; the sheep still counts as fed, as on Paper.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;canEntityGrief(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;)Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$eatPlant(boolean allowed, @Local(ordinal = 0) BlockPos pos) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !allowed) {
            return allowed;
        }
        return !EntityWorldMixinSupport.removalRefused(
                handler, level, mob, pos, level.getBlockState(pos));
    }

    /**
     * Target: the second {@code canEntityGrief} call of {@code EatBlockGoal#tick}, the grass block
     * below. Reason: a refusal keeps the grass block.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;canEntityGrief(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;)Z",
                            ordinal = 1),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$eatGrassBlock(boolean allowed, @Local(ordinal = 1) BlockPos pos) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !allowed) {
            return allowed;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, level, mob, pos, Blocks.DIRT.defaultBlockState());
    }
}
