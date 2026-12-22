// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.bridge.ConfigurationOrderPort;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.RunningOnDifferentThreadException;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The hold of ADR-018 Amendment D (gap G3, inbound half). A plugin that observes the client's
 * configuration payloads synchronously (ProtocolLib) gets each of them re-injected from the server
 * thread, one scheduler hop later, while the unobserved pong goes straight on. NeoForge's {@code
 * handlePong} (id 0) then runs {@code runConfiguration} before the client's {@code
 * minecraft:register} or {@code neoforge:network} answer was handled. While a granted plugin runs,
 * the pong is held: a server-owned task is queued on the plugin scheduler behind the plugins' own
 * hops, and it hands the original handler back to the connection's event loop, behind the packets
 * the hops re-injected. The handler still runs on Netty, in the same order relative to its own
 * connection's other packets; only its start is later (one tick at most, once per login).
 *
 * <p>The port is published when a plugin runtime with the NMS grant exists and cleared at disarm;
 * with no port the hold is off.
 */
public final class ConfigPongHold {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private static volatile ConfigurationOrderPort port;

    private ConfigPongHold() {}

    static void publish(ConfigurationOrderPort order) {
        port = order;
    }

    static void clear() {
        port = null;
    }

    /** The published port, for the tests that put it back. */
    static ConfigurationOrderPort published() {
        return port;
    }

    /**
     * Called by {@code ConfigPongHoldMixin} for an armed pong with id 0. Only a call on the
     * connection's event loop is held. A handler that ends in {@code
     * PacketUtils.ensureRunningOnSameThread} is run again by the server thread, through this same
     * wrapper: holding that second call would hold the pong for ever.
     */
    public static void hold(
            ServerConfigurationPacketListenerImpl listener,
            ServerboundPongPacket packet,
            Operation<Void> original) {
        ConfigurationOrderPort order = port;
        Connection connection = listener.getConnection();
        if (order == null
                || connection.channel() == null
                || !connection.channel().eventLoop().inEventLoop()) {
            original.call(packet);
            return;
        }
        try {
            order.afterPluginInboundHops(() -> release(connection, listener, packet, original));
        } catch (RuntimeException e) { // RejectedExecutionException, or any scheduling failure
            LOGGER.warn(
                    "Could not hold the pong of {} behind the plugins' inbound hops ({}); the"
                            + " negotiation continues without the hold",
                    connection.getRemoteAddress(),
                    e instanceof RejectedExecutionException ? "scheduler closed" : e.toString());
            original.call(packet);
        }
    }

    /**
     * Server thread: the original handler goes back to the event loop, behind the re-injected. It
     * runs as a task of the plugin scheduler, so nothing may escape it.
     */
    private static void release(
            Connection connection,
            ServerConfigurationPacketListenerImpl listener,
            ServerboundPongPacket packet,
            Operation<Void> original) {
        try {
            connection
                    .channel()
                    .eventLoop()
                    .execute(() -> handle(connection, listener, packet, original));
        } catch (Throwable t) {
            LOGGER.warn("Could not release the pong of {}", connection.getRemoteAddress(), t);
        }
    }

    /** Event loop: what {@code Connection#channelRead0} does around the handler. */
    private static void handle(
            Connection connection,
            ServerConfigurationPacketListenerImpl listener,
            ServerboundPongPacket packet,
            Operation<Void> original) {
        // The connection moved on to another listener, closed, or a kick waits in the send queue
        // (ADR-018 E.6): drop.
        if (connection.getPacketListener() != listener || !listener.isAcceptingMessages()) {
            return;
        }
        try {
            original.call(packet);
        } catch (RunningOnDifferentThreadException handedToTheServerThread) {
            // As vanilla: not an error.
        } catch (RejectedExecutionException shuttingDown) {
            connection.disconnect(Component.translatable("multiplayer.disconnect.server_shutdown"));
        } catch (ClassCastException invalid) {
            LOGGER.error("Received {} that couldn't be processed", packet.getClass(), invalid);
            connection.disconnect(Component.translatable("multiplayer.disconnect.invalid_packet"));
        } catch (Throwable t) {
            // As if the handler had thrown in the pipeline.
            connection.channel().pipeline().fireExceptionCaught(t);
        }
    }
}
