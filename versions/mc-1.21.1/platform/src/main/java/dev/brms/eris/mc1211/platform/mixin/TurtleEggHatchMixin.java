// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: a turtle egg cracks ({@code BlockGrowEvent}) or hatches ({@code BlockFadeEvent}). */
@Mixin(value = TurtleEggBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class TurtleEggHatchMixin {

    /**
     * Target: the {@code onSand} test of {@code TurtleEggBlock#randomTick}. Reason: the last
     * condition before the sound, the write and the turtles.
     */
    @ModifyExpressionValue(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/TurtleEggBlock;onSand(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$hatch(
            boolean onSand,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        if (!onSand || FireMixinSupport.serverLevel((Level) level) == null) {
            return onSand;
        }
        int hatch = state.getValue(TurtleEggBlock.HATCH);
        if (hatch < 2) {
            GrowthMixinSupport.Grow grow = GrowthMixinSupport.grow();
            return grow == null
                    || !GrowthMixinSupport.growRefused(
                            grow, level, pos, state.setValue(TurtleEggBlock.HATCH, hatch + 1));
        }
        return !GrowthMixinSupport.removalRefused(level, pos);
    }

    /**
     * Target: the {@code setBlock} of the same method. Reason: writes the state a plugin edited.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$crack(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.takeEdit(level, pos, flags);
    }
}
