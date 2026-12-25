// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code CommonHooks#onChangeGameType}, what {@code ServerPlayer#setGameMode} asks before
 * anything changes. Reason (ADR-043 section 2): the game mode event sees the result of {@code
 * PlayerChangeGameModeEvent} after every mod and a cancel of it is final. A mod's cancel (null)
 * fires nothing.
 */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class CommonHooksGameModeMixin {

    @ModifyExpressionValue(
            method = "onChangeGameType",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/GameType;Lnet/minecraft/world/level/GameType;)Lnet/neoforged/neoforge/event/entity/player/PlayerEvent$PlayerChangeGameModeEvent;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static PlayerEvent.PlayerChangeGameModeEvent eris$modeAsked(
            PlayerEvent.PlayerChangeGameModeEvent event) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        if (hook != null) {
            PlayerStateMixinSupport.gameModeAsked(hook, event);
        }
        return event;
    }

    // The first return is the one after the event, the only place its local is in scope.
    @ModifyReturnValue(
            method = "onChangeGameType",
            at = @At(value = "RETURN", ordinal = 0),
            require = 1)
    private static GameType eris$gameMode(
            GameType result, @Local PlayerEvent.PlayerChangeGameModeEvent event) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        return hook == null ? result : PlayerStateMixinSupport.gameMode(hook, event, result);
    }

    // The second return: the player already had the mode, so no event was built.
    @ModifyReturnValue(
            method = "onChangeGameType",
            at = @At(value = "RETURN", ordinal = 1),
            require = 1)
    private static GameType eris$modeUnchanged(
            GameType result, @Local(argsOnly = true) Player player) {
        PlayerStateMixinSupport.GameModes hook = PlayerStateMixinSupport.gameModes();
        if (hook != null) {
            PlayerStateMixinSupport.gameModeUnchanged(hook, player);
        }
        return result;
    }
}
