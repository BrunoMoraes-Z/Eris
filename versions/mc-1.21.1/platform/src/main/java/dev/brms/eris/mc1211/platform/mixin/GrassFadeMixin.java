// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: covered grass and mycelium turn to dirt ({@code BlockFadeEvent}). */
@Mixin(value = SpreadingSnowyDirtBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class GrassFadeMixin {

    /**
     * Target: the first {@code setBlockAndUpdate} of {@code SpreadingSnowyDirtBlock#randomTick}.
     * Reason: the dirt; the second one spreads.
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
    private boolean eris$death(ServerLevel level, BlockPos pos, BlockState state) {
        return !GrowthMixinSupport.fadeRefused(level, pos, state);
    }
}
