// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.WaterFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code dropResources} of {@code WaterFluid#beforeDestroyingBlock}. Reason: as {@code
 * PistonBreakBlockMixin}; the source is noted by {@code FlowingFluidSourceMixin}.
 */
@Mixin(value = WaterFluid.class, priority = ProtectionMixinPriority.VALUE)
abstract class WaterFluidBreakMixin {

    @WrapOperation(
            method = "beforeDestroyingBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"),
            require = 1)
    private void eris$drops(
            BlockState state,
            LevelAccessor level,
            BlockPos at,
            BlockEntity blockEntity,
            Operation<Void> original) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.breaking();
        BlockPos source = MachineMixinSupport.fluidSource();
        if (handler == null || source == null || !(level instanceof ServerLevel server)) {
            original.call(state, level, at, blockEntity);
            return;
        }
        Object previous = handler.breaking(server, at, source);
        try {
            original.call(state, level, at, blockEntity);
        } finally {
            handler.broken(previous);
        }
    }
}
