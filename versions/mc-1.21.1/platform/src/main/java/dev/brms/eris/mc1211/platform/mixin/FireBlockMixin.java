// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.TntPrime;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 fire: spread ({@code BlockIgniteEvent} and {@code BlockSpreadEvent}) and burning ({@code
 * BlockBurnEvent}). No NeoForge event exists for either.
 */
@Mixin(value = FireBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireBlockMixin {

    /**
     * Target: the second {@code setBlock} of {@code FireBlock#tick}, the one that places fire (the
     * first only updates the age). Reason: fire the spread events after the game's random roll and
     * rain test, and skip the placement when refused.
     */
    @WrapWithCondition(
            method =
                    "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 1),
            require = 1)
    private boolean eris$spread(
            ServerLevel level,
            BlockPos target,
            BlockState state,
            int flags,
            @Local(argsOnly = true) BlockPos source) {
        FireMixinSupport.Handler handler = FireMixinSupport.spreading();
        if (handler == null || FireMixinSupport.serverLevel((Level) level) == null) {
            return true;
        }
        return handler.spread(level, target, state, flags, source);
    }

    /**
     * Target: the {@code nextInt} roll of {@code FireBlock#checkBurnOut} against the flammability.
     * Reason: refuse a burn before the block is told it caught fire (TNT would already be primed).
     * A refusal answers the flammability itself, so the game's {@code roll < flammability} fails.
     */
    @ModifyExpressionValue(
            method =
                    "checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;ILnet/minecraft/core/Direction;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/util/RandomSource;nextInt(I)I",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$burn(
            int roll,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Direction face,
            @Local(ordinal = 2) int flammability) {
        FireMixinSupport.Handler handler = FireMixinSupport.burn();
        if (handler == null && BlockActionMixinSupport.tnt() == null || roll >= flammability) {
            return roll;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return roll;
        }
        if (handler != null && handler.burnRefused(server, pos, face)) {
            return flammability;
        }
        // ADR-071 B6: TNTPrimeEvent after BlockBurnEvent, as on Paper. A refusal keeps the block.
        return level.getBlockState(pos).getBlock() instanceof TntBlock
                        && BlockActionMixinSupport.tntRefused(
                                level,
                                pos,
                                TntPrime.Cause.FIRE,
                                TntPrime.Reason.FIRE,
                                null,
                                pos.relative(face))
                ? flammability
                : roll;
    }
}
