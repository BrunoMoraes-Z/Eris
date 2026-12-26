// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a silverfish hides in a block ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Silverfish$SilverfishMergeWithStoneGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class SilverfishMergeMixin extends RandomStrollGoal {

    private SilverfishMergeMixin(PathfinderMob mob) {
        super(mob, 1.0);
    }

    /**
     * Target: the {@code isCompatibleHostBlock} call of {@code SilverfishMergeWithStoneGoal#start}.
     * Reason: a refusal keeps the block, and the silverfish stays.
     */
    @ModifyExpressionValue(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/InfestedBlock;isCompatibleHostBlock(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$silverfishMerge(
            boolean compatible, @Local BlockPos pos, @Local BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !compatible) {
            return compatible;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, mob.level(), mob, pos, InfestedBlock.infestedStateByHost(state));
    }
}
