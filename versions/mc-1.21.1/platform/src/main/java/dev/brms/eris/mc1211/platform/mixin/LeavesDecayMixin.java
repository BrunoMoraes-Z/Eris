// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: leaves without a trunk decay ({@code LeavesDecayEvent}). */
@Mixin(value = LeavesBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class LeavesDecayMixin {

    /**
     * Target: the {@code decaying} call of {@code LeavesBlock#randomTick}. Reason: before the
     * drops. A block a handler changed is left alone.
     */
    @ModifyExpressionValue(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/LeavesBlock;decaying(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$decay(
            boolean decaying,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        GrowthMixinSupport.Decay handler = GrowthMixinSupport.decay();
        if (handler == null || !decaying || FireMixinSupport.serverLevel((Level) level) == null) {
            return decaying;
        }
        return !handler.decayRefused(level, pos) && level.getBlockState(pos) == state;
    }
}
