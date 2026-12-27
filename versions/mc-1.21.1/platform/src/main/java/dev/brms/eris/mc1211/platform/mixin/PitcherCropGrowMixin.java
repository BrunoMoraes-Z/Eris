// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: a pitcher crop grows ({@code BlockGrowEvent}); one question for both halves. */
@Mixin(value = PitcherCropBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class PitcherCropGrowMixin {

    /**
     * Target: the first {@code setBlock} of {@code PitcherCropBlock#grow}. Reason: the lower half.
     */
    @WrapWithCondition(
            method = "grow",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 0),
            require = 1)
    private boolean eris$lowerGrowth(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        // Only a two block age has the upper write that reads and forgets the decision.
        return state.getValue(PitcherCropBlock.AGE) >= 3
                ? GrowthMixinSupport.growWriteBeforeMore(level, pos, state, flags)
                : GrowthMixinSupport.growWrite(level, pos, state, flags);
    }

    /**
     * Target: the second {@code setBlock} of {@code PitcherCropBlock#grow}. Reason: a refused
     * growth gets no upper half.
     */
    @WrapWithCondition(
            method = "grow",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 1),
            require = 1)
    private boolean eris$upperGrowth(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return !GrowthMixinSupport.takeSkipped();
    }
}
