// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: fire goes out ({@code BlockFadeEvent}). Burning a block away is {@code BlockBurnEvent}
 * ({@link FireBlockMixin}).
 */
@Mixin(value = FireBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireFadeMixin {

    /** Target: the four {@code removeBlock} calls of {@code FireBlock#tick}. Reason: going out. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 4)
    private boolean eris$out(ServerLevel level, BlockPos pos, boolean moving) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }

    /**
     * Target: the return of {@code FireBlock#updateShape}. Reason: fire that lost its support. Also
     * runs in world generation, where the level is not a {@code ServerLevel}.
     */
    @ModifyReturnValue(method = "updateShape", at = @At("RETURN"), require = 1)
    private BlockState eris$lostSupport(
            BlockState result,
            @Local(argsOnly = true, ordinal = 0) BlockState state,
            @Local(argsOnly = true) LevelAccessor level,
            @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        if (GrowthMixinSupport.fade() == null
                || !result.isAir()
                || !(level instanceof ServerLevel server)
                || !GrowthMixinSupport.fadeRefused(server, pos, result)) {
            return result;
        }
        return state;
    }
}
