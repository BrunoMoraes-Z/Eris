// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071: a filled cauldron changed by the world ({@code CauldronLevelChangeEvent}). */
@Mixin(value = LayeredCauldronBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class LayeredCauldronBlockMixin {

    @Shadow @Final private Biome.Precipitation precipitationType;

    /**
     * Target: the {@code clearFire} call of {@code entityInside}. Reason: as on Paper, a refusal
     * leaves the entity burning and the cauldron full. An entity that may not interact only loses
     * its fire, as without plugins, and nothing is asked.
     */
    @Inject(
            method = "entityInside",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;clearFire()V"),
            cancellable = true,
            require = 1)
    private void eris$extinguish(
            BlockState state,
            Level level,
            BlockPos pos,
            Entity entity,
            CallbackInfo ci,
            @Share("eris$extinguished") LocalRef<BlockState> edit) {
        if (LevelChangeMixinSupport.cauldron() == null || !entity.mayInteract(level, pos)) {
            return;
        }
        int left = state.getValue(LayeredCauldronBlock.LEVEL) - 1;
        BlockState base =
                precipitationType == Biome.Precipitation.SNOW
                        ? Blocks.WATER_CAULDRON.defaultBlockState()
                        : state;
        BlockState next =
                left == 0
                        ? Blocks.CAULDRON.defaultBlockState()
                        : base.setValue(LayeredCauldronBlock.LEVEL, left);
        BlockState result =
                LevelChangeMixinSupport.cauldronChange(
                        level, pos, next, entity, LevelChangeMixinSupport.Reason.EXTINGUISH);
        if (result == null) {
            ci.cancel();
        } else if (result != next) {
            edit.set(result);
        }
    }

    /**
     * Target: the {@code handleEntityOnFireInside} call of {@code entityInside}. Reason: write the
     * state a plugin asked for in place of the game's.
     */
    @WrapOperation(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/LayeredCauldronBlock;handleEntityOnFireInside(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"),
            require = 1)
    private void eris$extinguished(
            LayeredCauldronBlock block,
            BlockState state,
            Level level,
            BlockPos pos,
            Operation<Void> original,
            @Share("eris$extinguished") LocalRef<BlockState> edit) {
        BlockState result = edit.get();
        if (result == null) {
            original.call(block, state, level, pos);
            return;
        }
        level.setBlockAndUpdate(pos, result);
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(result));
    }

    /** Target: the write of {@code handlePrecipitation}. Reason: rain or snow raises the level. */
    @WrapOperation(
            method = "handlePrecipitation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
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

    /** Target: the game event of {@code handlePrecipitation}. Reason: none for a refused fill. */
    @WrapWithCondition(
            method = "handlePrecipitation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"),
            require = 1)
    private boolean eris$precipitationHeard(
            Level level,
            Holder<GameEvent> event,
            BlockPos pos,
            GameEvent.Context context,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: the write of {@code receiveStalactiteDrip}. Reason: a drip raises the level. */
    @WrapOperation(
            method = "receiveStalactiteDrip",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
    private boolean eris$drip(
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

    /** Target: the game event of {@code receiveStalactiteDrip}. Reason: none when refused. */
    @WrapWithCondition(
            method = "receiveStalactiteDrip",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"),
            require = 1)
    private boolean eris$dripHeard(
            Level level,
            Holder<GameEvent> event,
            BlockPos pos,
            GameEvent.Context context,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: the level event of {@code receiveStalactiteDrip}. Reason: no sound when refused. */
    @WrapWithCondition(
            method = "receiveStalactiteDrip",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private boolean eris$dripSound(
            Level level,
            int type,
            BlockPos pos,
            int data,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
