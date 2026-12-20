// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ErisKickState;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the "left the game" broadcast in {@code ServerGamePacketListenerImpl#
 * removePlayerFromWorld}. Reason: the leave message a {@code PlayerKickEvent} handler chose (see
 * {@link ServerCommonPacketListenerImplMixin}) replaces the default text, and empty text suppresses
 * it, as on Paper. A disconnect that no kick hook touched broadcasts the game's message unchanged.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1000)
abstract class ServerGamePacketListenerImplMixin {

    @WrapOperation(
            method = "removePlayerFromWorld",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"),
            require = 1)
    private void eris$leaveMessage(
            PlayerList list, Component message, boolean overlay, Operation<Void> original) {
        if (PlatformHooks.KICK.active() && (Object) this instanceof ErisKickState state) {
            Component custom = state.eris$leaveMessage();
            if (custom != null) {
                if (!custom.getString().isEmpty()) {
                    original.call(list, custom, overlay);
                }
                return;
            }
        }
        original.call(list, message, overlay);
    }
}
