// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: sugar cane grows a block ({@code BlockGrowEvent}). The age is written either way. */
@Mixin(value = SugarCaneBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SugarCaneGrowMixin {

    /**
     * Target: the {@code setBlockAndUpdate} of {@code SugarCaneBlock#randomTick}. Reason: the new
     * block above.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
    private boolean eris$growth(ServerLevel level, BlockPos pos, BlockState state) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, 3);
    }
}
