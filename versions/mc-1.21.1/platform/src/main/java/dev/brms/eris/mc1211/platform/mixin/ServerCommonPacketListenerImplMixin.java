// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ErisKickState;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.KickDelivery;
import dev.brms.eris.mc1211.platform.bridge.LoginFlow;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)}, the one method
 * every server-side kick goes through ({@code /kick}, timeouts, movement and chat violations, the
 * duplicate login, mods calling {@code connection.disconnect}). Reason: Paper's {@code
 * PlayerKickEvent}; NeoForge has no event for kicks. Only the play phase is hooked (the
 * configuration phase has no player to name); the handler wraps the call, so a mod that wraps or
 * injects into the same method keeps working around it. The event may cancel the kick, replace the
 * reason and set the message of the later "left the game" broadcast, which {@link
 * ServerGamePacketListenerImplMixin} applies.
 *
 * <p>Second target: the {@code executeBlocking(handleDisconnection)} call in the same method, which
 * removes and saves the player inline when the channel is already closed. Reason: inside a plugin
 * handler the removal waits until the action that raised the event is over ({@link KickDelivery}).
 *
 * <p>With no plugins {@link PlatformHooks#KICK} is off and both handlers call the original.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = 1000)
abstract class ServerCommonPacketListenerImplMixin implements ErisKickState {

    @Unique private Component eris$leave;
    @Unique private boolean eris$kicked;
    @Unique private boolean eris$inKick;
    @Unique private boolean eris$leaving;

    @WrapWithCondition(
            method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/MinecraftServer;executeBlocking(Ljava/lang/Runnable;)V"),
            require = 1)
    private boolean eris$removeNow(MinecraftServer server, Runnable removal) {
        if (KickDelivery.later((ServerCommonPacketListenerImpl) (Object) this)) {
            eris$leaving = true;
            return false;
        }
        return true;
    }

    @WrapMethod(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", require = 1)
    private void eris$kick(DisconnectionDetails details, Operation<Void> original) {
        if (!PlatformHooks.KICK.active()
                || eris$inKick
                || eris$kicked
                || !((Object) this instanceof ServerGamePacketListenerImpl game)) {
            original.call(details);
            return;
        }
        LoginFlow.KickDecision decision;
        eris$inKick = true;
        try {
            decision = LoginFlow.kick(game.player, details);
        } finally {
            eris$inKick = false;
        }
        if (decision == null) {
            original.call(details);
            return;
        }
        if (decision.cancelled()) {
            return;
        }
        if (decision.leaveMessage() != null) {
            eris$leave = decision.leaveMessage();
        }
        eris$kicked = true;
        original.call(decision.details() != null ? decision.details() : details);
    }

    @Override
    public boolean eris$leaving() {
        return eris$leaving;
    }

    @Override
    public Component eris$leaveMessage() {
        return eris$leave;
    }

    @Override
    public void eris$leaveMessage(Component message) {
        eris$leave = message;
    }

    @Override
    public boolean eris$kicked() {
        return eris$kicked;
    }

    @Override
    public void eris$kicked(boolean kicked) {
        eris$kicked = kicked;
    }
}
