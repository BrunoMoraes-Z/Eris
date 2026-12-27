// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: lit redstone ore goes dark ({@code BlockFadeEvent}). */
@Mixin(value = RedStoneOreBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class RedStoneOreFadeMixin {

    /** Target: the {@code setBlock} of {@code RedStoneOreBlock#randomTick}. Reason: the fade. */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$unlit(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return !GrowthMixinSupport.fadeRefused(level, pos, state);
    }
}
