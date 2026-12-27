// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: a sweet berry bush grows ({@code BlockGrowEvent}). */
@Mixin(value = SweetBerryBushBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SweetBerryGrowMixin {

    /**
     * Target: the {@code setBlock} of {@code SweetBerryBushBlock#randomTick}. Reason: natural
     * growth.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$tickGrowth(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWriteBeforeMore(level, pos, state, flags);
    }

    /**
     * Target: the {@code fireCropGrowPost} call of the same method. Reason: a refused growth is not
     * announced.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;fireCropGrowPost(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
            require = 1)
    private boolean eris$post(Level level, BlockPos pos, BlockState state) {
        return !GrowthMixinSupport.skipped();
    }

    /** Target: the {@code gameEvent} call of the same method. Reason: nothing changed. */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"),
            require = 1)
    private boolean eris$gameEvent(
            ServerLevel level, Holder<GameEvent> event, BlockPos pos, GameEvent.Context context) {
        return !GrowthMixinSupport.takeSkipped();
    }

    /**
     * Target: the {@code setBlock} of {@code SweetBerryBushBlock#performBonemeal}. Reason: bone
     * meal.
     */
    @WrapWithCondition(
            method = "performBonemeal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$bonemealGrowth(
            ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.growWrite(level, pos, state, flags);
    }
}
