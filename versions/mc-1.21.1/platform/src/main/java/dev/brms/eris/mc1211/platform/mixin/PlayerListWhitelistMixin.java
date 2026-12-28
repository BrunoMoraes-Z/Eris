// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.ServerFlow;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code PlayerList}. Reason: NeoForge has no event for the whitelist (ADR-070).
 *
 * <ul>
 *   <li>{@code setUsingWhiteList} (head): {@code WhitelistToggleEvent};
 *   <li>{@code canPlayerLogin} (wrapped call of {@code isWhiteListed}): {@code
 *       ProfileWhitelistVerifyEvent}, only during the check of the configuration phase. The game
 *       asks the ban list before and the IP bans and the player limit after, so both stay.
 * </ul>
 *
 * With no listener the switches are off and both handlers only call the game.
 */
@Mixin(value = PlayerList.class, priority = 1000)
abstract class PlayerListWhitelistMixin {

    @Inject(method = "setUsingWhiteList", at = @At("HEAD"), require = 1)
    private void eris$toggle(boolean enabled, CallbackInfo ci) {
        if (PlatformHooks.WHITELIST_TOGGLE.active()) {
            ServerFlow.toggle(enabled);
        }
    }

    @WrapOperation(
            method = "canPlayerLogin",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;isWhiteListed(Lcom/mojang/authlib/GameProfile;)Z"),
            require = 1)
    private boolean eris$verify(PlayerList list, GameProfile profile, Operation<Boolean> original) {
        boolean allowed = original.call(list, profile);
        return PlatformHooks.WHITELIST_CHECK.active()
                ? ServerFlow.whitelisted(list, profile, allowed)
                : allowed;
    }
}
