// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PingMixinSupport;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.network.ServerHandshakePacketListenerImpl;
import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerHandshakePacketListenerImpl#handleIntention}. Reason: {@code
 * PaperServerListPingEvent} gives plugins the host, port and protocol of the handshake (ADR-069
 * section 4), which the game drops before the status request arrives. They are noted on the new
 * status listener, and only while a plugin listens.
 */
@Mixin(value = ServerHandshakePacketListenerImpl.class, priority = 1000)
abstract class ServerHandshakePacketListenerImplMixin {

    @ModifyExpressionValue(
            method = "handleIntention",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/network/protocol/status/ServerStatus;Lnet/minecraft/network/Connection;)Lnet/minecraft/server/network/ServerStatusPacketListenerImpl;"),
            require = 1)
    private ServerStatusPacketListenerImpl eris$note(
            ServerStatusPacketListenerImpl listener, ClientIntentionPacket intention) {
        if (PingMixinSupport.handler() != null) {
            ((PingMixinSupport.Listener) listener)
                    .eris$handshake(
                            intention.hostName(), intention.port(), intention.protocolVersion());
        }
        return listener;
    }
}
