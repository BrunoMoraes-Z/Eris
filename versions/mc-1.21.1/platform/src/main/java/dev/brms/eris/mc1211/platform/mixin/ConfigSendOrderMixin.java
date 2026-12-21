// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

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
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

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
 * <p>It wraps the call (MixinExtras {@code @WrapMethod}), so a mod that injects into or wraps the
 * same method keeps working around it; the deferred call is the original, so those wrappers run on
 * the server thread with it. With no grant {@link NegotiationGuardState#grantedPluginEnabled} is
 * {@code false} and the handler calls the original at once; it allocates nothing.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = 1000)
abstract class ConfigSendOrderMixin {

    @Shadow @Final protected MinecraftServer server;
    @Shadow @Final protected Connection connection;

    /** Created on the first deferred send, only for a configuration listener. */
    @Unique private volatile ConfigSendQueue eris$queue;

    @WrapMethod(
            method =
                    "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            require = 1)
    private void eris$orderedSend(
            Packet<?> packet, PacketSendListener listener, Operation<Void> original) {
        // A tiny shell: with no grant the C2 compiler inlines it, prunes the slow path (never
        // taken) and scalar-replaces the Operation, so the hot send allocates nothing.
        if (!NegotiationGuardState.grantedPluginEnabled()) {
            original.call(packet, listener);
            return;
        }
        eris$orderedSendSlow(packet, listener, original);
    }

    @Unique
    private void eris$orderedSendSlow(
            Packet<?> packet, PacketSendListener listener, Operation<Void> original) {
        if (!ConfigSendQueue.isConfiguration((ServerCommonPacketListenerImpl) (Object) this)) {
            original.call(packet, listener);
            return;
        }
        ConfigSendQueue queue = eris$queue;
        if (packet instanceof ClientboundDisconnectPacket) {
            // A kick is never deferred: what is queued behind it would be lost anyway.
            if (queue != null) {
                queue.discard();
            }
            original.call(packet, listener);
            return;
        }
        boolean serverThread = server.isSameThread();
        if ((queue != null && queue.discarded())
                || (serverThread && (queue == null || !queue.active()))) {
            original.call(packet, listener);
            return;
        }
        // NeoForge's own validation throws on the caller; do not move that to the server thread.
        NetworkRegistry.checkPacket(
                packet,
                (net.minecraft.network.protocol.common.ServerCommonPacketListener) (Object) this);
        if (queue == null) {
            synchronized (this) {
                queue = eris$queue;
                if (queue == null) {
                    queue = new ConfigSendQueue(connection, server);
                    eris$queue = queue;
                }
            }
        }
        queue.add(packet, listener, original);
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
