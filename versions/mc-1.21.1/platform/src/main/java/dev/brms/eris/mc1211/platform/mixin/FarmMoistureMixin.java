// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: farmland gets wetter or drier ({@code MoistureChangeEvent}). Random ticks: hot. */
@Mixin(value = FarmBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FarmMoistureMixin {

    /** Target: both moisture writes of {@code FarmBlock#randomTick}. Reason: ask the plugins. */
    @WrapOperation(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 2)
    private boolean eris$moisture(
            ServerLevel level,
            BlockPos pos,
            BlockState next,
            int flags,
            Operation<Boolean> original) {
        LevelChangeMixinSupport.Moisture handler = LevelChangeMixinSupport.moisture();
        if (handler == null) {
            return original.call(level, pos, next, flags);
        }
        BlockState result = handler.moisten(level, pos, next);
        return result != null && original.call(level, pos, result, flags);
    }
}
