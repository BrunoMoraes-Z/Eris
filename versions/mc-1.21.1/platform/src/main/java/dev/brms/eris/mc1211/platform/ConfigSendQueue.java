// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The configuration-phase send queue of one connection (ADR-018 Amendment C.2, gap G3).
 *
 * <p>NeoForge 21.1.268 sends its configuration payloads from the connection's Netty thread ({@code
 * handleLoginAcknowledgement}, {@code handlePong} and {@code handleCustomPayload} have no {@code
 * ensureRunningOnSameThread}). ProtocolLib reschedules a packet that has a synchronous listener to
 * the main thread when it is sent from any other thread and lets unobserved packets pass, so the
 * observed payloads arrive after later ones, or not at all. While a plugin with the NMS grant runs
 * ({@link NegotiationGuardState}), a send from a non-server thread to a configuration listener is
 * validated on the caller and then handed to the server thread, in order. Once one send of a
 * connection is deferred, every later send of that connection (from any thread) joins the same FIFO
 * until it is empty, so nothing overtakes. Handlers, mod tasks and {@code
 * RegisterConfigurationTasksEvent} listeners still run on Netty; only the send moves.
 *
 * <p>This is the state; the injection is {@code ConfigSendOrderMixin}. It is not a pipeline
 * handler. One queue belongs to one listener instance, so a reconfiguration (a new listener) starts
 * with a clean one and the queue dies with its listener.
 */
public final class ConfigSendQueue {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /** One deferred send: the packet, its listener, and the original call to make later. */
    private record Entry(Packet<?> packet, PacketSendListener listener, Operation<Void> original) {}

    private final Connection connection;
    private final MinecraftServer server;
    private final Queue<Entry> entries = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private volatile boolean discarded;

    public ConfigSendQueue(Connection connection, MinecraftServer server) {
        this.connection = connection;
        this.server = server;
    }

    /** Whether sends must join this queue (something is queued or a drain is pending). */
    public boolean active() {
        return !discarded && (scheduled.get() || !entries.isEmpty());
    }

    /** Whether the queue was dropped by a disconnect; sends then go through directly. */
    public boolean discarded() {
        return discarded;
    }

    /** A disconnect: forget what is queued; nothing is sent after it. */
    public void discard() {
        discarded = true;
        entries.clear();
    }

    /** Appends a send; the first one of a burst schedules the drain on the server thread. */
    public void add(Packet<?> packet, PacketSendListener listener, Operation<Void> original) {
        entries.add(new Entry(packet, listener, original));
        if (scheduled.compareAndSet(false, true)) {
            server.execute(this::drain);
        }
    }

    /** Server thread: sends everything queued, in order, until the queue is empty. */
    void drain() {
        for (; ; ) {
            Entry entry;
            while ((entry = entries.poll()) != null) {
                send(entry);
            }
            scheduled.set(false);
            // A send added between the last poll and the reset saw the flag set and did not
            // schedule: pick it up here.
            if (entries.isEmpty() || !scheduled.compareAndSet(false, true)) {
                return;
            }
        }
    }

    private void send(Entry entry) {
        // The drop paths below never call PacketSendListener#onFailure: vanilla does not either
        // for a send on a closed channel, so the omission is deliberate and matches it.
        if (discarded || !connection.isConnected()) {
            return; // the connection closed before the drain: nothing to say
        }
        if (!outboundIsConfiguration()) {
            LOGGER.warn(
                    "Dropped a deferred configuration packet of {} ({}): the connection left the"
                            + " CONFIGURATION phase before it could be sent",
                    connection.getRemoteAddress(),
                    entry.packet().getClass().getName());
            return;
        }
        try {
            entry.original().call(entry.packet(), entry.listener());
        } catch (Throwable t) {
            // The caller returned long ago; the failure must not reach the server's task loop.
            LOGGER.warn(
                    "A deferred configuration packet of {} ({}) could not be sent",
                    connection.getRemoteAddress(),
                    entry.packet().getClass().getName(),
                    t);
        }
    }

    /**
     * {@code Connection} keeps no field for the outbound protocol; the encoder of the pipeline is
     * the authority (a read-only lookup, no handler is touched). After the terminal packet of a
     * phase the encoder is the unconfigured placeholder until the next protocol is set up, and only
     * a packet queued after the phase ended can see that. An encoder that cannot be read is not a
     * reason to drop.
     */
    private boolean outboundIsConfiguration() {
        if (connection.channel() == null) {
            return true;
        }
        Object encoder = connection.channel().pipeline().get("encoder");
        if (encoder instanceof PacketEncoder<?> packetEncoder) {
            return packetEncoder.getProtocolInfo().id() == ConnectionProtocol.CONFIGURATION;
        }
        return connection.channel().pipeline().get("outbound_config") == null;
    }

    /** Whether {@code listener} is a configuration listener (the only kind this applies to). */
    public static boolean isConfiguration(ServerCommonPacketListenerImpl listener) {
        return listener
                instanceof net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
    }
}
