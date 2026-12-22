// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: a fluid flowing down or sideways ({@code BlockFromToEvent}). No NeoForge event exists.
 * The calls are in the shared base class, so a mod fluid that extends it is covered even when it
 * overrides {@code spreadTo}; a mod fluid with spreading code of its own is not. The hooks are on
 * the calls the game makes once it decided the fluid can flow there: changing {@code canSpreadTo}
 * instead would send a source refused downwards sideways.
 */
@Mixin(value = FlowingFluid.class, priority = ProtectionMixinPriority.VALUE)
abstract class FlowingFluidMixin {

    /**
     * Target: the {@code spreadTo} call of {@code FlowingFluid#spread}, the flow down. Reason: ask
     * the plugins, and remember a refusal for the source count that follows.
     */
    @WrapWithCondition(
            method =
                    "spread(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;spreadTo(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)V"),
            require = 1)
    private boolean eris$flowDown(
            FlowingFluid fluid,
            LevelAccessor level,
            BlockPos target,
            BlockState targetState,
            Direction direction,
            FluidState newFluid,
            @Local(argsOnly = true) BlockPos source) {
        FluidMixinSupport.Flow handler = FluidMixinSupport.flow();
        if (handler == null) {
            return true;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return true;
        }
        boolean refused = handler.flowRefused(server, source, direction);
        FluidMixinSupport.downRefused(refused);
        return !refused;
    }

    /**
     * Target: the {@code sourceNeighborCount} call of {@code FlowingFluid#spread}. Reason: three
     * source neighbours make the game spread sideways after the flow down; right after a refused
     * one the whole spread of that tick ends, as on Paper.
     */
    @ModifyExpressionValue(
            method =
                    "spread(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;sourceNeighborCount(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$afterRefusedFlow(int count, @Local(argsOnly = true) Level level) {
        return FluidMixinSupport.takeDownRefused(level) ? 0 : count;
    }

    /**
     * Target: the {@code spreadTo} call of {@code FlowingFluid#spreadToSides}. Reason: ask the
     * plugins, once per side the fluid can flow to.
     */
    @WrapWithCondition(
            method =
                    "spreadToSides(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;spreadTo(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)V"),
            require = 1)
    private boolean eris$flowSide(
            FlowingFluid fluid,
            LevelAccessor level,
            BlockPos target,
            BlockState targetState,
            Direction direction,
            FluidState newFluid,
            @Local(argsOnly = true) BlockPos source) {
        FluidMixinSupport.Flow handler = FluidMixinSupport.flow();
        if (handler == null) {
            return true;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server == null || !handler.flowRefused(server, source, direction);
    }
}
