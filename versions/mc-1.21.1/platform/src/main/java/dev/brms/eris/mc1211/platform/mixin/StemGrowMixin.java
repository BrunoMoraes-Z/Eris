// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: a stem ages or bears fruit ({@code BlockGrowEvent}). */
@Mixin(value = StemBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class StemGrowMixin {

    /** Target: the {@code setBlock} of {@code StemBlock#randomTick}. Reason: the stem ages. */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$ageGrowth(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, flags);
    }

    /**
     * Target: the first {@code setBlockAndUpdate} of {@code StemBlock#randomTick}. Reason: the
     * fruit appears at its own position.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                            ordinal = 0),
            require = 1)
    private boolean eris$fruitGrowth(ServerLevel level, BlockPos pos, BlockState state) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, 3);
    }

    /**
     * Target: the second {@code setBlockAndUpdate} of {@code StemBlock#randomTick}. Reason: no
     * attached stem for a refused fruit.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                            ordinal = 1),
            require = 1)
    private boolean eris$attach(ServerLevel level, BlockPos pos, BlockState state) {
        return !GrowthMixinSupport.skipped();
    }

    /** Target: the {@code setBlock} of {@code StemBlock#performBonemeal}. Reason: bone meal. */
    @WrapWithCondition(
            method = "performBonemeal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$bonemealGrowth(
            ServerLevel level, BlockPos pos, BlockState state, int flags) {
        boolean run = GrowthMixinSupport.growWrite(level, pos, state, flags);
        // At full age the game ticks the stem with the state it meant to set.
        if (!run && state.getValue(StemBlock.AGE) == 7) {
            GrowthMixinSupport.skipFollowing();
        }
        return run;
    }

    /**
     * Target: the {@code randomTick} call of {@code StemBlock#performBonemeal}. Reason: a refused
     * or edited age grows no fruit from the state the game meant to set.
     */
    @WrapWithCondition(
            method = "performBonemeal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1)
    private boolean eris$tickAfterBonemeal(
            BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return !GrowthMixinSupport.takeSkipped();
    }
}
