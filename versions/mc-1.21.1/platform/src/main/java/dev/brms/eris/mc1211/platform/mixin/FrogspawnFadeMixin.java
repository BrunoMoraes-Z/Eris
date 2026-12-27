// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FrogspawnBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: frogspawn hatches ({@code BlockFadeEvent}). */
@Mixin(value = FrogspawnBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FrogspawnFadeMixin {

    /**
     * Target: the {@code hatchFrogspawn} call of {@code FrogspawnBlock#tick}. Reason: before the
     * block, the sound and the tadpoles.
     */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/FrogspawnBlock;hatchFrogspawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"),
            require = 1)
    private boolean eris$hatch(
            FrogspawnBlock block, ServerLevel level, BlockPos pos, RandomSource random) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }
}
