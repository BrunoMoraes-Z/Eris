// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PingMixinSupport;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerStatusPacketListenerImpl}. Reason: {@code PaperServerListPingEvent} (ADR-069
 * section 4); NeoForge has no event for the answer of the server list. While a plugin listens the
 * status packet leaves later, from a platform pool (ADR-009 Amendment G), so the ping that follows
 * is held until then: the game answers it with a pong and closes the connection.
 *
 * <p>Both fields are touched only on the event loop of the connection, where the game handles the
 * two packets. With no subscriber nothing changes.
 */
@Mixin(value = ServerStatusPacketListenerImpl.class, priority = 1000)
abstract class ServerStatusPacketListenerImplMixin implements PingMixinSupport.Listener {

    @Shadow @Final private static Component DISCONNECT_REASON;

    @Unique private String eris$hostname = "";
    @Unique private int eris$port;
    @Unique private int eris$protocol;
    @Unique private boolean eris$pending;
    @Unique private ServerboundPingRequestPacket eris$heldPing;

    @Override
    public void eris$handshake(String hostname, int port, int protocol) {
        eris$hostname = hostname;
        eris$port = port;
        eris$protocol = protocol;
    }

    @WrapOperation(
            method = "handleStatusRequest",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;)V"),
            require = 1)
    private void eris$answer(Connection connection, Packet<?> packet, Operation<Void> original) {
        PingMixinSupport.Handler handler = PingMixinSupport.handler();
        if (handler == null
                || !(packet instanceof ClientboundStatusResponsePacket response)
                || connection.channel() == null) {
            original.call(connection, packet);
            return;
        }
        eris$pending = true;
        handler.answer(
                connection,
                response,
                eris$hostname,
                eris$port,
                eris$protocol,
                answer -> {
                    eris$pending = false;
                    ServerboundPingRequestPacket held = eris$heldPing;
                    eris$heldPing = null;
                    if (!connection.isConnected()) {
                        return;
                    }
                    if (answer == null) {
                        connection.disconnect(DISCONNECT_REASON);
                        return;
                    }
                    original.call(connection, answer);
                    if (held != null) {
                        ((ServerStatusPacketListenerImpl) (Object) this).handlePingRequest(held);
                    }
                });
    }

    @WrapMethod(method = "handlePingRequest", require = 1)
    private void eris$holdPing(ServerboundPingRequestPacket packet, Operation<Void> original) {
        if (eris$pending) {
            if (eris$heldPing == null) {
                eris$heldPing = packet;
            }
            return;
        }
        original.call(packet);
    }
}
