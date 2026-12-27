// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: cocoa grows ({@code BlockGrowEvent}). */
@Mixin(value = CocoaBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class CocoaGrowMixin {

    /** Target: the {@code setBlock} of {@code CocoaBlock#randomTick}. Reason: natural growth. */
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

    /** Target: the {@code setBlock} of {@code CocoaBlock#performBonemeal}. Reason: bone meal. */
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
        return GrowthMixinSupport.growWrite(level, pos, state, flags);
    }
}
