// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code setGameMode} call of the hardcore respawn branch of {@code
 * ServerGamePacketListenerImpl#handleClientCommand}. Reason (ADR-043 section 2): the cause {@code
 * HARDCORE_DEATH}; the receiver is unchanged.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplHardcoreMixin {

    @ModifyReceiver(
            method = "handleClientCommand",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setGameMode(Lnet/minecraft/world/level/GameType;)Z"),
            require = 1)
    private ServerPlayer eris$hardcoreCause(ServerPlayer player, GameType mode) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        if (hook != null) {
            PlayerStateMixinSupport.gameModeCause(
                    hook, player, GameModeChange.Cause.HARDCORE_DEATH);
        }
        return player;
    }
}
