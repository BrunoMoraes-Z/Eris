// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: a vine grows another face on its own block ({@code BlockGrowEvent}). New vine blocks are
 * a spread, not this hook.
 */
@Mixin(value = VineBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class VineGrowMixin {

    /**
     * Target: the sixth {@code setBlock} of {@code VineBlock#randomTick}. Reason: a new side face
     * on the same block.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 5),
            require = 1)
    private boolean eris$sideFace(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWrite(level, pos, state, flags);
    }

    /**
     * Target: the seventh {@code setBlock} of {@code VineBlock#randomTick}. Reason: a new top face
     * on the same block.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 6),
            require = 1)
    private boolean eris$topFace(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWrite(level, pos, state, flags);
    }
}
