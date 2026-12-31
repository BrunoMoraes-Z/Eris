// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code beforeDestroyingBlock} call of {@code FlowingFluid#spreadTo}. Reason: only
 * here is the side the fluid came from known (ADR-071 I5). Without a listener it costs one volatile
 * read.
 */
@Mixin(value = FlowingFluid.class, priority = ProtectionMixinPriority.VALUE)
abstract class FlowingFluidSourceMixin {

    @WrapOperation(
            method = "spreadTo",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;beforeDestroyingBlock(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
            require = 1)
    private void eris$source(
            FlowingFluid fluid,
            LevelAccessor level,
            BlockPos pos,
            BlockState state,
            Operation<Void> original,
            @Local(argsOnly = true) Direction direction) {
        System.out.println(
                "DBG spread " + pos + " " + state + " " + MachineMixinSupport.breaking());
        if (MachineMixinSupport.breaking() == null || !(level instanceof ServerLevel)) {
            original.call(fluid, level, pos, state);
            return;
        }
        BlockPos before = MachineMixinSupport.fluidSource(pos.relative(direction.getOpposite()));
        try {
            original.call(fluid, level, pos, state);
        } finally {
            MachineMixinSupport.fluidSource(before);
        }
    }
}
