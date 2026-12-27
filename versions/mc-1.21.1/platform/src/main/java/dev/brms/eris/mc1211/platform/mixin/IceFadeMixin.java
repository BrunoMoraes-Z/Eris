// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: ice melts, frosted ice included ({@code BlockFadeEvent}). */
@Mixin(value = IceBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class IceFadeMixin {

    /** Target: the {@code removeBlock} of {@code IceBlock#melt}. Reason: ice that evaporates. */
    @WrapWithCondition(
            method = "melt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1)
    private boolean eris$vanish(Level level, BlockPos pos, boolean moving) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }

    /**
     * Target: the {@code setBlockAndUpdate} of the same method. Reason: ice that turns to water.
     */
    @WrapWithCondition(
            method = "melt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
    private boolean eris$melt(Level level, BlockPos pos, BlockState state) {
        boolean refused = GrowthMixinSupport.fadeRefused(level, pos, state);
        if (refused) {
            GrowthMixinSupport.skipFollowing();
        }
        return !refused;
    }

    /** Target: the {@code neighborChanged} of the same method. Reason: nothing melted. */
    @WrapWithCondition(
            method = "melt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;neighborChanged(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;)V"),
            require = 1)
    private boolean eris$neighbour(Level level, BlockPos pos, Block block, BlockPos from) {
        return !GrowthMixinSupport.takeSkipped();
    }
}
