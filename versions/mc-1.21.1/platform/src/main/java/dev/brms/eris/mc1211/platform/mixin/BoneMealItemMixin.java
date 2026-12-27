// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: bone meal ({@code BlockFertilizeEvent} and {@code StructureGrowEvent}), for players,
 * mobs and machines.
 */
@Mixin(value = BoneMealItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class BoneMealItemMixin {

    /**
     * Target: the {@code performBonemeal} call of {@code BoneMealItem#applyBonemeal}. Reason: the
     * one place every bone meal on a block goes through, after {@code BonemealEvent}.
     */
    @WrapOperation(
            method = "applyBonemeal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/BonemealableBlock;performBonemeal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
            require = 1)
    private static void eris$bonemeal(
            BonemealableBlock block,
            ServerLevel level,
            RandomSource random,
            BlockPos pos,
            BlockState state,
            Operation<Void> original,
            @Local(argsOnly = true) Player player) {
        BoneMealSupport.Trees trees = BoneMealSupport.trees();
        if (trees == null || FireMixinSupport.serverLevel((Level) level) == null) {
            original.call(block, level, random, pos, state);
            return;
        }
        BoneMealSupport.bonemeal(
                trees, level, pos, player, () -> original.call(block, level, random, pos, state));
    }

    /**
     * Target: the {@code shrink} call of {@code BoneMealItem#applyBonemeal}. Reason: refused bone
     * meal of a dispenser, a mob or a machine is not used up.
     */
    @WrapWithCondition(
            method = "applyBonemeal",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            require = 1)
    private static boolean eris$shrink(ItemStack stack, int count) {
        return !BoneMealSupport.takeKeepBoneMeal();
    }

    /**
     * Target: the {@code growWaterPlant} call of {@code BoneMealItem#useOn}. Reason: marks the
     * player's use as bone meal.
     */
    @WrapOperation(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/BoneMealItem;growWaterPlant(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),
            require = 1)
    private boolean eris$waterPlant(
            ItemStack stack,
            Level level,
            BlockPos pos,
            Direction side,
            Operation<Boolean> original) {
        boolean grown = original.call(stack, level, pos, side);
        if (grown && BoneMealSupport.trees() != null) {
            BoneMealSupport.waterPlanted(level, pos);
        }
        return grown;
    }
}
