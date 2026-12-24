// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.server.commands.GameModeCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code setGameMode} call of {@code GameModeCommand#setMode}. Reason (ADR-043 section
 * 2): the game mode event reports the cause {@code COMMAND}; the receiver is unchanged.
 */
@Mixin(value = GameModeCommand.class, priority = ProtectionMixinPriority.VALUE)
abstract class GameModeCommandMixin {

    @ModifyReceiver(
            method = "setMode",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setGameMode(Lnet/minecraft/world/level/GameType;)Z"),
            require = 1)
    private static ServerPlayer eris$commandCause(ServerPlayer player, GameType mode) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        if (hook != null) {
            PlayerStateMixinSupport.gameModeCause(hook, player, GameModeChange.Cause.COMMAND);
        }
        return player;
    }
}
