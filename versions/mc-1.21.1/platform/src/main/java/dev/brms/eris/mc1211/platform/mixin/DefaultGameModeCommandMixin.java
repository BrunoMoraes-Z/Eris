// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.server.commands.DefaultGameModeCommands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code setGameMode} call of {@code DefaultGameModeCommands#setMode} (the forced game
 * mode). Reason (ADR-043 section 2): the cause {@code DEFAULT_GAMEMODE}; the receiver is unchanged.
 */
@Mixin(value = DefaultGameModeCommands.class, priority = ProtectionMixinPriority.VALUE)
abstract class DefaultGameModeCommandMixin {

    @ModifyReceiver(
            method = "setMode",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setGameMode(Lnet/minecraft/world/level/GameType;)Z"),
            require = 1)
    private static ServerPlayer eris$defaultCause(ServerPlayer player, GameType mode) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        if (hook != null) {
            PlayerStateMixinSupport.gameModeCause(
                    hook, player, GameModeChange.Cause.DEFAULT_GAMEMODE);
        }
        return player;
    }
}
