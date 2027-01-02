// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ErisJoinState;
import dev.brms.eris.mc1211.platform.ErisKickState;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the "left the game" broadcast in {@code ServerGamePacketListenerImpl#
 * removePlayerFromWorld}, and the end of that method (it also runs when the connection returns to
 * the configuration phase). Reasons: the leave message a {@code PlayerKickEvent} handler chose (see
 * {@link ServerCommonPacketListenerImplMixin}) replaces the default text, and empty text suppresses
 * it, as on Paper; and (ADR-034 B) while plugins subscribe to the quit hook the line, the kick
 * message being the default, is held until {@code PlayerLoggedOutEvent} so a {@code
 * PlayerQuitEvent} handler has the last word, as on Paper. A disconnect that no hook touched
 * broadcasts the game's message unchanged.
 *
 * <p>Also {@code shouldHandleMessage}: a player kicked from a plugin handler stays until the action
 * ends (see {@code KickDelivery}); nothing more it sends is handled, as Paper's processed
 * disconnect. Without plugins the flag is never set.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1000)
abstract class ServerGamePacketListenerImplMixin {

    @ModifyReturnValue(method = "shouldHandleMessage", at = @At("RETURN"), require = 1)
    private boolean eris$notWhileLeaving(boolean handled) {
        return handled && !((Object) this instanceof ErisKickState state && state.eris$leaving());
    }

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
        Component chosen = message;
        if (PlatformHooks.KICK.active() && (Object) this instanceof ErisKickState state) {
            Component custom = state.eris$leaveMessage();
            if (custom != null) {
                chosen = custom;
            }
        }
        if (PlatformHooks.QUIT.active()) {
            ErisJoinState.holdQuit(
                    ((ServerGamePacketListenerImpl) (Object) this).getPlayer(), chosen);
            return;
        }
        if (chosen != message) {
            if (!chosen.getString().isEmpty()) {
                original.call(list, chosen, overlay);
            }
            return;
        }
        original.call(list, message, overlay);
    }

    // Still held when PlayerList#remove did not fire the quit listener: send it to whoever stays.
    @Inject(method = "removePlayerFromWorld", at = @At("RETURN"), require = 0)
    private void eris$flushQuit(CallbackInfo ci) {
        if (!PlatformHooks.QUIT.active()) {
            return;
        }
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        ErisJoinState.flushQuit(self.getPlayer().server.getPlayerList(), self.getPlayer());
    }
}
