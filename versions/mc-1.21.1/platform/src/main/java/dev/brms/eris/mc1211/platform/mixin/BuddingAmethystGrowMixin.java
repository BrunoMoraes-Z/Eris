// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BuddingAmethystBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: an amethyst bud grows ({@code BlockGrowEvent}). A new small bud is a spread. */
@Mixin(value = BuddingAmethystBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BuddingAmethystGrowMixin {

    /**
     * Target: the {@code setBlockAndUpdate} of {@code BuddingAmethystBlock#randomTick}. Reason: the
     * next size of a bud.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
    private boolean eris$budGrowth(ServerLevel level, BlockPos pos, BlockState state) {
        return state.is(Blocks.SMALL_AMETHYST_BUD)
                || GrowthMixinSupport.growWrite(level, pos, state, 3);
    }
}
