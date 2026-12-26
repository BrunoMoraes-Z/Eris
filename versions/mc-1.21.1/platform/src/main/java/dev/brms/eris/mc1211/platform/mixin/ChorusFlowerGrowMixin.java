// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: a chorus flower dies ({@code BlockGrowEvent}). Its growth into new blocks is a spread.
 */
@Mixin(value = ChorusFlowerBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class ChorusFlowerGrowMixin {

    /**
     * Target: the {@code setBlock} of {@code ChorusFlowerBlock#placeDeadFlower}. Reason: the flower
     * reaches its last age.
     */
    @WrapWithCondition(
            method = "placeDeadFlower",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$death(Level level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, flags);
    }

    /** Target: the {@code levelEvent} of the same method. Reason: no effect for a refused death. */
    @WrapWithCondition(
            method = "placeDeadFlower",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private boolean eris$deathEffect(Level level, int type, BlockPos pos, int data) {
        return !GrowthMixinSupport.skipped();
    }
}
