// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 B5: {@code PlayerBedFailEnterEvent} at a bed, vanilla's or a mod's that keeps {@code
 * BedBlock#useWithoutItem}.
 */
@Mixin(value = BedBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BedFailMixin {

    private static final String USE =
            "useWithoutItem(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)"
                    + "Lnet/minecraft/world/InteractionResult;";

    /**
     * Target: the {@code startSleepInBed} call. Reason: the event of a refused sleep. When the
     * plugins changed nothing the game's own result goes on, and its message with it.
     */
    @WrapOperation(
            method = USE,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;startSleepInBed("
                                            + "Lnet/minecraft/core/BlockPos;)"
                                            + "Lcom/mojang/datafixers/util/Either;"),
            require = 1)
    private Either<Player.BedSleepingProblem, Unit> eris$failed(
            Player player,
            BlockPos bed,
            Operation<Either<Player.BedSleepingProblem, Unit>> original) {
        Either<Player.BedSleepingProblem, Unit> result = original.call(player, bed);
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null
                || result.left().isEmpty()
                || !PlayerMomentMixinSupport.real(player)
                || !hook.bedFailed((ServerPlayer) player, bed, result.left().get())) {
            return result;
        }
        // The value is only used to show the message.
        return Either.right(Unit.INSTANCE);
    }

    /**
     * Target: the first {@code removeBlock}, of a bed about to explode where beds do not work.
     * Reason: NeoForge keeps vanilla's early explosion, so no sleep is tried; Paper asks first. An
     * occupied bed explodes without the event, as on Paper.
     */
    @Inject(
            method = USE,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;removeBlock("
                                            + "Lnet/minecraft/core/BlockPos;Z)Z",
                            ordinal = 0),
            cancellable = true,
            require = 1)
    private void eris$explodes(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hit,
            CallbackInfoReturnable<InteractionResult> cir) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook != null
                && !state.getValue(BedBlock.OCCUPIED)
                && PlayerMomentMixinSupport.real(player)
                && hook.keepBed((ServerPlayer) player, pos)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
