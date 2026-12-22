// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ConfigSendQueue;
import dev.brms.eris.mc1211.platform.ConfigSendQueueHolder;
import dev.brms.eris.mc1211.platform.ConfigTaskResume;
import dev.brms.eris.mc1211.platform.NegotiationGuardState;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerCommonPacketListenerImpl#send(Packet, PacketSendListener)} (every
 * clientbound packet of the CONFIGURATION and PLAY phases) and {@code #disconnect(
 * DisconnectionDetails)}. Reason: ADR-018 Amendments C.2 and E.2 (gap G3). NeoForge sends its
 * configuration payloads, and kicks, from the Netty thread, and ProtocolLib reschedules the
 * observed packets to the main thread and lets the others pass, so they arrive late, out of order,
 * or not at all. With a plugin holding the NMS grant, a send or a disconnect from a non-server
 * thread on a configuration listener is handed to the server thread in FIFO order ({@link
 * ConfigSendQueue}); the handlers, mod tasks and events stay on Netty.
 *
 * <p>The send is a MixinExtras {@code @WrapWithCondition} on the {@code Connection#send} call of
 * the method, so other mods' injections into {@code send} keep working around it and run on the
 * caller. With no grant and no queue the condition is one flag read and one field read, and nothing
 * is allocated (no {@code Operation}, no {@code CallbackInfo}). The {@code disconnect} wrap is a
 * {@code @WrapMethod}: a kick is not a hot path, and other mods' injections into {@code disconnect}
 * run inside {@code original}, once per call, on the thread that drains the queue.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = 1000)
abstract class ConfigSendOrderMixin implements ConfigSendQueueHolder {

    @Shadow @Final protected MinecraftServer server;
    @Shadow @Final protected Connection connection;

    /** Created on the first deferred send or kick, only for a configuration listener. */
    @Unique private volatile ConfigSendQueue eris$queue;

    @Override
    public ConfigSendQueue eris$sendQueue() {
        return eris$queue;
    }

    /**
     * Wraps the {@code Connection#send} call at the end of {@code send}: NeoForge's own {@code
     * NetworkRegistry.checkPacket} and the terminal-packet bookkeeping have already run on the
     * caller thread, so the validation is eager by construction. Returning {@code false} skips the
     * call, which the queue makes later on the server thread. A condition wrap allocates no {@code
     * Operation}. A listener that has a queue keeps using it whatever the flag says (E.3).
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
        if (!NegotiationGuardState.grantedPluginEnabled() && eris$queue == null) {
            return true;
        }
        return eris$sendNow(packet, listener, flush);
    }

    /** Whether the send goes through now; {@code false} when it was queued. */
    @Unique
    private boolean eris$sendNow(Packet<?> packet, PacketSendListener listener, boolean flush) {
        if (!((Object) this instanceof ServerConfigurationPacketListenerImpl)) {
            return true;
        }
        ConfigSendQueue queue = eris$queue;
        if (queue == null) {
            if (server.isSameThread() || server.isStopped()) {
                return true; // nothing is queued, so nothing can be overtaken
            }
            queue = eris$createQueue();
        }
        return queue.send(packet, listener, flush);
    }

    @Unique
    private synchronized ConfigSendQueue eris$createQueue() {
        ConfigSendQueue queue = eris$queue;
        if (queue == null) {
            // Bound to this listener: the connection's current listener may be another one.
            queue = new ConfigSendQueue(connection, server, this::eris$resumeTaskStartIfAny);
            eris$queue = queue;
        }
        return queue;
    }

    /** Nothing when {@code ConfigDisconnectPendingMixin} is left out of a run (test property). */
    @Unique
    private void eris$resumeTaskStartIfAny() {
        if ((Object) this instanceof ConfigTaskResume listener) {
            listener.eris$resumeTaskStart();
        }
    }

    @WrapMethod(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", require = 1)
    private void eris$queueDisconnect(DisconnectionDetails details, Operation<Void> original) {
        if ((NegotiationGuardState.grantedPluginEnabled() || eris$queue != null)
                && (Object) this instanceof ServerConfigurationPacketListenerImpl) {
            ConfigSendQueue queue = eris$queue;
            // Off the server thread the kick is queued even with an empty queue: packets that were
            // drained may still wait on the event loop, and an inline close would overtake them.
            if (queue == null && !server.isSameThread() && !server.isStopped()) {
                queue = eris$createQueue();
            }
            if (queue != null && !queue.disconnect(details, original)) {
                return;
            }
        }
        original.call(details);
    }
}
