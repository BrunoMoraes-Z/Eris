// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ConfigSendQueue;
import dev.brms.eris.mc1211.platform.NegotiationGuardState;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerCommonPacketListenerImpl#send(Packet, PacketSendListener)} (every
 * clientbound packet of the CONFIGURATION and PLAY phases) and {@code #disconnect(
 * DisconnectionDetails)}. Reason: ADR-018 Amendment C.2 (gap G3). NeoForge sends its configuration
 * payloads from the Netty thread, and ProtocolLib reschedules the observed ones to the main thread
 * and lets the others pass, so the payloads arrive late, out of order, or not at all. With a plugin
 * holding the NMS grant, a send from a non-server thread to a configuration listener is validated
 * on the caller and handed to the server thread in FIFO order ({@link ConfigSendQueue}); the
 * handlers, mod tasks and events stay on Netty.
 *
 * <p>The send is a MixinExtras {@code @WrapWithCondition} on the {@code Connection#send} call of
 * the method, so other mods' injections into {@code send} keep working around it and run on the
 * caller. With no grant {@link NegotiationGuardState#grantedPluginEnabled} is {@code false}, the
 * condition is one flag read, and nothing is allocated (no {@code Operation}, no {@code
 * CallbackInfo}). The {@code disconnect} wrap is {@code @WrapMethod}: a kick is not a hot path.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = 1000)
abstract class ConfigSendOrderMixin {

    @Shadow @Final protected MinecraftServer server;
    @Shadow @Final protected Connection connection;

    /** Created on the first deferred send, only for a configuration listener. */
    @Unique private volatile ConfigSendQueue eris$queue;

    /**
     * Wraps the {@code Connection#send} call at the end of {@code send}: NeoForge's own {@code
     * NetworkRegistry.checkPacket} and the terminal-packet bookkeeping have already run on the
     * caller thread, so the validation is eager by construction. Returning {@code false} skips the
     * call, which the queue makes later on the server thread. A condition wrap allocates no {@code
     * Operation}: with no grant this is a static flag test and nothing else, independent of escape
     * analysis.
     */
    @WrapWithCondition(
            method =
                    "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;Z)V"),
            require = 1)
    private boolean eris$send(
            Connection target, Packet<?> packet, PacketSendListener listener, boolean flush) {
        if (!NegotiationGuardState.grantedPluginEnabled()) {
            return true;
        }
        return eris$sendNow(packet, listener, flush);
    }

    /** Whether the send goes through now; {@code false} when it was queued. */
    @Unique
    private boolean eris$sendNow(Packet<?> packet, PacketSendListener listener, boolean flush) {
        if (!ConfigSendQueue.isConfiguration((ServerCommonPacketListenerImpl) (Object) this)) {
            return true;
        }
        ConfigSendQueue queue = eris$queue;
        if (packet instanceof ClientboundDisconnectPacket) {
            // A kick is never deferred: what is queued behind it would be lost anyway.
            if (queue != null) {
                queue.discard();
            }
            return true;
        }
        if ((queue != null && queue.discarded())
                || (server.isSameThread() && (queue == null || !queue.active()))) {
            return true;
        }
        if (queue == null) {
            synchronized (this) {
                queue = eris$queue;
                if (queue == null) {
                    queue = new ConfigSendQueue(connection, server);
                    eris$queue = queue;
                }
            }
        }
        queue.add(packet, listener, flush);
        return false;
    }

    @WrapMethod(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", require = 1)
    private void eris$discardOnDisconnect(DisconnectionDetails details, Operation<Void> original) {
        if (NegotiationGuardState.grantedPluginEnabled()) {
            ConfigSendQueue queue = eris$queue;
            if (queue != null) {
                queue.discard();
            }
        }
        original.call(details);
    }
}
