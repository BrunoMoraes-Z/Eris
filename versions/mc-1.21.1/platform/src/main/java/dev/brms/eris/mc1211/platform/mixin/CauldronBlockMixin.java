// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: an empty cauldron filled by rain, snow or a drip ({@code CauldronLevelChangeEvent}). An
 * edited state stays; Paper writes the game's own over it after rain.
 */
@Mixin(value = CauldronBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class CauldronBlockMixin {

    /** Target: both writes of {@code handlePrecipitation}. Reason: rain or snow fills it. */
    @WrapOperation(
            method = "handlePrecipitation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 2)
    private boolean eris$precipitation(
            Level level,
            BlockPos pos,
            BlockState next,
            Operation<Boolean> original,
            @Share("eris$refused") LocalBooleanRef refused) {
        BlockState result =
                LevelChangeMixinSupport.cauldronChange(
                        level, pos, next, null, LevelChangeMixinSupport.Reason.NATURAL_FILL);
        refused.set(result == null);
        return result != null && original.call(level, pos, result);
    }

    /** Target: the game events of {@code handlePrecipitation}. Reason: none for a refused fill. */
    @WrapWithCondition(
            method = "handlePrecipitation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;gameEvent(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;)V"),
            require = 2)
    private boolean eris$precipitationHeard(
            Level level,
            Entity entity,
            Holder<GameEvent> event,
            BlockPos pos,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /**
     * Target: the {@code handleCauldronDrip} call of {@code receiveStalactiteDrip}. Reason:
     * NeoForge fills an empty cauldron there, water and lava included, so the game's own writes
     * below it are no longer reached. Its conditions are repeated to know the state it would set.
     */
    @WrapOperation(
            method = "receiveStalactiteDrip",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/fluids/FluidType;handleCauldronDrip(Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1)
    private boolean eris$drip(
            FluidType type, Fluid fluid, Level level, BlockPos pos, Operation<Boolean> original) {
        FluidType.DripstoneDripInfo drip = type.getDripInfo();
        if (LevelChangeMixinSupport.cauldron() == null
                || drip == null
                || !(fluid instanceof FlowingFluid flowing)
                || !fluid.isSource(flowing.getSource(false))) {
            return original.call(type, fluid, level, pos);
        }
        BlockState next = drip.filledCauldron().defaultBlockState();
        BlockState result =
                LevelChangeMixinSupport.cauldronChange(
                        level, pos, next, null, LevelChangeMixinSupport.Reason.NATURAL_FILL);
        if (result == next) {
            return original.call(type, fluid, level, pos);
        }
        if (result != null) {
            level.setBlockAndUpdate(pos, result);
            level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(result));
        }
        // Handled either way: the game's own drip code must not fill it.
        return true;
    }
}
