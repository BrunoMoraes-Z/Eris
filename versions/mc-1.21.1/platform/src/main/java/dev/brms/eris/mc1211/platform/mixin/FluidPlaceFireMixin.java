// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 fire: fire set by a fluid (lava, and any fluid interaction declared with a fire result)
 * fires {@code BlockIgniteEvent} with cause {@code LAVA}. NeoForge's {@code FluidPlaceBlockEvent}
 * ignores a cancel, so the hook is on the value its hook method returns, after every listener. A
 * result that is not fire is left alone (formation is a later track).
 */
@Mixin(value = EventHooks.class, priority = FireMixinPriority.VALUE)
abstract class FluidPlaceFireMixin {

    /**
     * Target: the return of {@code EventHooks#fireFluidPlaceBlockEvent}. Reason: a refusal answers
     * the state already there, so the caller's write changes nothing.
     */
    @ModifyReturnValue(
            method =
                    "fireFluidPlaceBlockEvent(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"),
            require = 1)
    private static BlockState eris$lavaFire(
            BlockState placed,
            LevelAccessor level,
            BlockPos pos,
            BlockPos liquidPos,
            BlockState proposed) {
        FireMixinSupport.Handler handler = FireMixinSupport.ignite();
        if (handler == null || !(placed.getBlock() instanceof BaseFireBlock)) {
            return placed;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return placed;
        }
        BlockState current = server.getBlockState(pos);
        return current != placed
                        && handler.igniteRefused(
                                server, pos, BlockIgnite.Cause.LAVA, liquidPos, null)
                ? server.getBlockState(pos)
                : placed;
    }
}
