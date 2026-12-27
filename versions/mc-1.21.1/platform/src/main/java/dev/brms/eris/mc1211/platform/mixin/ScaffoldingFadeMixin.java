// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: unsupported scaffolding breaks or falls ({@code BlockFadeEvent}). */
@Mixin(value = ScaffoldingBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class ScaffoldingFadeMixin {

    /**
     * Target: the {@code FallingBlockEntity.fall} call of {@code ScaffoldingBlock#tick}. Reason:
     * the block would fall.
     */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/item/FallingBlockEntity;fall(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/entity/item/FallingBlockEntity;"),
            require = 1)
    private boolean eris$fall(Level level, BlockPos pos, BlockState state) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }

    /** Target: the {@code destroyBlock} of the same method. Reason: the block would break. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1)
    private boolean eris$broken(ServerLevel level, BlockPos pos, boolean drop) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }
}
