// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.CoralFanBlock;
import net.minecraft.world.level.block.CoralPlantBlock;
import net.minecraft.world.level.block.CoralWallFanBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: coral out of water dies ({@code BlockFadeEvent}). */
@Mixin(
        value = {
            CoralBlock.class,
            CoralPlantBlock.class,
            CoralFanBlock.class,
            CoralWallFanBlock.class
        },
        priority = ProtectionMixinPriority.VALUE)
abstract class CoralFadeMixin {

    /** Target: the {@code setBlock} of each {@code tick}. Reason: the coral turns dead. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$death(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return !GrowthMixinSupport.fadeRefused(level, pos, state);
    }
}
