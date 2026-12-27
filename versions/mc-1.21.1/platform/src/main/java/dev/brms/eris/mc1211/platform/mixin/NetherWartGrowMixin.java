// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: nether wart grows ({@code BlockGrowEvent}). */
@Mixin(value = NetherWartBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class NetherWartGrowMixin {

    /**
     * Target: the {@code setBlock} of {@code NetherWartBlock#randomTick}. Reason: natural growth.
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
}
