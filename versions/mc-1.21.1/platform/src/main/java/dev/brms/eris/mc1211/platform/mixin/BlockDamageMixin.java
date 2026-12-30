// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import dev.brms.eris.mc1211.platform.BlockDamageMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ServerPlayerGameMode#handleBlockBreakAction}, start branch. Reason (ADR-067):
 * {@code BlockDamageEvent} fires after the block reacted to the hit and its progress is known, and
 * before the test whether it breaks at once, where Paper fires it. A value hook cannot leave the
 * method, so it is an {@code @Inject}. It runs once per click.
 */
@Mixin(value = ServerPlayerGameMode.class, priority = ProtectionMixinPriority.VALUE)
abstract class BlockDamageMixin {

    @Shadow @Final protected ServerPlayer player;

    @Inject(
            method = "handleBlockBreakAction",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z",
                            ordinal = 0),
            slice =
                    @Slice(
                            from =
                                    @At(
                                            value = "INVOKE",
                                            target =
                                                    "Lnet/minecraft/world/level/block/state/BlockState;getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F",
                                            ordinal = 0),
                            to = @At(value = "CONSTANT", args = "stringValue=insta mine")),
            cancellable = true,
            require = 1)
    private void eris$damage(
            BlockPos pos,
            ServerboundPlayerActionPacket.Action action,
            Direction face,
            int maxBuildHeight,
            int sequence,
            CallbackInfo ci,
            @Local LocalFloatRef progress) {
        BlockDamageMixinSupport.Handler handler = BlockDamageMixinSupport.handler();
        if (handler == null) {
            return;
        }
        float next = handler.damaged(player, pos, face, progress.get());
        if (Float.isNaN(next)) {
            ci.cancel();
        } else {
            progress.set(next);
        }
    }

    /**
     * {@code BlockDamageAbortEvent} (ADR-071 track A1): the end of the abort branch, where Paper
     * raises it. A mod that cancels the left click leaves the method before.
     */
    @Inject(
            method = "handleBlockBreakAction",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayerGameMode;debugLogging(Lnet/minecraft/core/BlockPos;ZILjava/lang/String;)V",
                            ordinal = 0,
                            shift = At.Shift.AFTER),
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=aborted destroying")),
            require = 1)
    private void eris$abort(
            BlockPos pos,
            ServerboundPlayerActionPacket.Action action,
            Direction face,
            int maxBuildHeight,
            int sequence,
            CallbackInfo ci) {
        BlockDamageMixinSupport.Aborts handler = BlockDamageMixinSupport.aborts();
        if (handler != null) {
            handler.aborted(player, pos);
        }
    }
}
