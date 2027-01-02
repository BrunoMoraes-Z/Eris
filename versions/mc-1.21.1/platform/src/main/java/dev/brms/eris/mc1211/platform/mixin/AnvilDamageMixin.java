// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the block lambda of {@code AnvilMenu#onTake}. Reason: {@code AnvilDamagedEvent} (ADR-071
 * track I6), asked after the game's own roll and before the block changes. With the event cancelled
 * the block and its sounds are left out, as on Paper.
 */
@Mixin(value = AnvilMenu.class, priority = 1100)
abstract class AnvilDamageMixin {

    @WrapOperation(
            method = "lambda$onTake$2",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/AnvilBlock;damage("
                                            + "Lnet/minecraft/world/level/block/state/BlockState;)"
                                            + "Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1)
    private static BlockState eris$ask(
            BlockState current,
            Operation<BlockState> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Share("eris$refused") LocalBooleanRef refused) {
        BlockState damaged = original.call(current);
        StationMixinSupport.AnvilHandler handler = StationMixinSupport.anvil();
        if (handler == null) {
            return damaged;
        }
        StationMixinSupport.Damage damage =
                handler.damage(player, level, pos, current, damaged);
        if (damage.refused()) {
            refused.set(true);
            return current; // the write that follows is skipped
        }
        return damage.state();
    }

    @WrapWithCondition(
            method = "lambda$onTake$2",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock("
                                            + "Lnet/minecraft/core/BlockPos;"
                                            + "Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private static boolean eris$write(
            Level level,
            BlockPos pos,
            BlockState state,
            int flags,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    @WrapWithCondition(
            method = "lambda$onTake$2",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;levelEvent("
                                            + "ILnet/minecraft/core/BlockPos;I)V"),
            require = 3)
    private static boolean eris$sound(
            Level level,
            int type,
            BlockPos pos,
            int data,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
