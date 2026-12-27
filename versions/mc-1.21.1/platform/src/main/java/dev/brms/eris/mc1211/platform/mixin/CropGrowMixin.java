// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: crops grow ({@code BlockGrowEvent}), by random tick and by bone meal. A mod crop that
 * keeps these methods is covered.
 */
@Mixin(value = CropBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class CropGrowMixin {

    /**
     * Target: the {@code setBlock} of {@code CropBlock#randomTick}. Reason: asked after the game's
     * roll and {@code CropGrowEvent.Pre}; the post event follows the decision.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$tickGrowth(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, flags);
    }

    /** Target: the {@code setBlock} of {@code CropBlock#growCrops}. Reason: bone meal growth. */
    @WrapWithCondition(
            method = "growCrops",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$bonemealGrowth(Level level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWrite(level, pos, state, flags);
    }
}
