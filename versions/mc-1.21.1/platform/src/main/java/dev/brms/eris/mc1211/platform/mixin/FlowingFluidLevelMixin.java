// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: the level of a flowing fluid changes ({@code FluidLevelChangeEvent}). Fluid ticks: hot.
 * A refusal ends the tick of the fluid as on Paper: nothing is written, scheduled or spread.
 */
@Mixin(value = FlowingFluid.class, priority = ProtectionMixinPriority.VALUE)
abstract class FlowingFluidLevelMixin {

    /** Target: both level writes of {@code FlowingFluid#tick}. Reason: ask the plugins. */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 2)
    private boolean eris$level(
            Level level,
            BlockPos pos,
            BlockState next,
            int flags,
            Operation<Boolean> original,
            @Share("eris$refused") LocalBooleanRef refused) {
        LevelChangeMixinSupport.FluidLevel handler = LevelChangeMixinSupport.fluidLevel();
        if (handler == null) {
            return original.call(level, pos, next, flags);
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return original.call(level, pos, next, flags);
        }
        BlockState result = handler.level(server, pos, next);
        refused.set(result == null);
        return result != null && original.call(level, pos, result, flags);
    }

    /** Target: the {@code scheduleTick} of {@code tick}. Reason: none for a refused change. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;scheduleTick(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/Fluid;I)V"),
            require = 1)
    private boolean eris$schedule(
            Level level,
            BlockPos pos,
            Fluid fluid,
            int delay,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: the neighbour update of {@code tick}. Reason: none for a refused change. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;updateNeighborsAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V"),
            require = 1)
    private boolean eris$neighbours(
            Level level,
            BlockPos pos,
            Block block,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: the {@code spread} call of {@code tick}. Reason: none after a refused change. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;spread(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;)V"),
            require = 1)
    private boolean eris$spread(
            FlowingFluid fluid,
            Level level,
            BlockPos pos,
            FluidState state,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
