// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SnowLayerBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: snow melts by block light ({@code BlockFadeEvent}). */
@Mixin(value = SnowLayerBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SnowLayerFadeMixin {

    /**
     * Target: the {@code getBrightness} call of {@code SnowLayerBlock#randomTick}. Reason: the
     * drops come before the removal, so a refusal answers a light too low to melt.
     */
    @ModifyExpressionValue(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getBrightness(Lnet/minecraft/world/level/LightLayer;Lnet/minecraft/core/BlockPos;)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$melt(
            int light,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        return light > 11 && GrowthMixinSupport.removalRefused(level, pos) ? 0 : light;
    }
}
