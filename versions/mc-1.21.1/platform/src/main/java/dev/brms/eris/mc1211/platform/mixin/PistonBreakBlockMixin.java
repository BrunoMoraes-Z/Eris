// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code dropResources} of {@code PistonBaseBlock#moveBlocks}. Reason: {@code
 * BlockBreakBlockEvent} needs the piston as the source (ADR-071 I5); the drops are then asked about
 * in NeoForge's {@code BlockDropsEvent}, after every mod. Priority: the protection one.
 */
@Mixin(value = PistonBaseBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class PistonBreakBlockMixin {

    @WrapOperation(
            method = "moveBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/piston/PistonBaseBlock;dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"),
            require = 1)
    private void eris$drops(
            BlockState state,
            LevelAccessor level,
            BlockPos at,
            BlockEntity blockEntity,
            Operation<Void> original,
            @Local(argsOnly = true) BlockPos piston) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.breaking();
        BlockPos source = piston;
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
