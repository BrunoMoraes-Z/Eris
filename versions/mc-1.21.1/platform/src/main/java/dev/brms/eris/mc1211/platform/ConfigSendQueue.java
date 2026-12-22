// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The configuration-phase queue of one connection (ADR-018 Amendments C.2 and E.2, gap G3).
 *
 * <p>NeoForge 21.1.268 sends its configuration payloads, and kicks, from the connection's Netty
 * thread. ProtocolLib reschedules a packet that has a synchronous listener to the main thread when
 * it is sent from any other thread and lets unobserved packets pass, so the observed payloads
 * arrive after later ones, or not at all. While a plugin with the NMS grant runs ({@link
 * NegotiationGuardState}), a send or a disconnect made off the server thread on a configuration
 * listener is an entry of one FIFO that the server thread drains. Nothing is discarded: a
 * disconnect follows the packets queued before it, and {@code original} then runs on the server
 * thread. Handlers, mod tasks and {@code RegisterConfigurationTasksEvent} listeners still run on
 * Netty; only the send and the kick move.
 *
 * <p>A server thread that does not take a queued disconnect within {@value #FALLBACK_SECONDS}
 * seconds is bypassed: the connection's event loop sends what precedes it, the disconnect packet,
 * and closes (ADR-018 E.2 item 3).
 *
 * <p>This is the state; the injections are {@code ConfigSendOrderMixin} and {@code
 * ConfigDisconnectPendingMixin}. It is not a pipeline handler. One queue belongs to one listener
 * instance, so a reconfiguration (a new listener) starts with a clean one. The lock is never held
 * during a send or a call of {@code original}.
 */
public final class ConfigSendQueue {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    static final long FALLBACK_SECONDS = 5;
    static final long FORCE_CLOSE_SECONDS = 1;

    /** The calls on the server that the queue makes; a seam for the tests. */
    interface ServerThreads {
        boolean isSameThread();

        boolean isStopped();

        /** Runs {@code task} on the server thread; inline once the server stopped. */
        void execute(Runnable task);

        static ServerThreads of(MinecraftServer server) {
            return new ServerThreads() {
                @Override
                public boolean isSameThread() {
                    return server.isSameThread();
                }

                @Override
                public boolean isStopped() {
                    return server.isStopped();
                }

                @Override
                public void execute(Runnable task) {
                    server.execute(task);
                }
            };
        }
    }

    private interface Entry {}

    /** One deferred send: the arguments of the {@code Connection#send} call that was skipped. */
    private record Send(Packet<?> packet, PacketSendListener listener, boolean flush)
            implements Entry {}

    /** One deferred kick: the reason and the wrapped {@code disconnect} of the listener. */
    private record Disconnect(DisconnectionDetails details, Operation<Void> original)
            implements Entry {}

    private final Connection connection;
    private final ServerThreads server;

    private final Object lock = new Object();
    // Guarded by lock.
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    // Guarded by lock: the thread that is sending the entries, or null.
    private Thread drainer;
    // Guarded by lock: a drain task is waiting on the server's task queue.
    private boolean scheduled;
    // Guarded by lock: a fallback check is waiting on the event loop, or ran.
    private boolean fallbackArmed;
    private DisconnectionDetails fallbackDetails;
    // Written under lock; disconnects that are queued or were carried out.
    private volatile int pendingDisconnects;

    public ConfigSendQueue(Connection connection, MinecraftServer server) {
        this(connection, ServerThreads.of(server));
    }

    ConfigSendQueue(Connection connection, ServerThreads server) {
        this.connection = connection;
        this.server = server;
    }

    /**
     * Whether a kick is queued or was carried out from this queue: the listener then accepts no
     * more messages, exactly as with the channel NeoForge would have closed (ADR-018 E.2 item 4).
     */
    public boolean disconnectPending() {
        return pendingDisconnects > 0;
    }

    /**
     * A send on the listener. Returns true when the caller must make it now (the server thread,
     * with everything queued before already sent), false when it was queued.
     */
    public boolean send(Packet<?> packet, PacketSendListener listener, boolean flush) {
        boolean inline = server.isSameThread() || server.isStopped();
        boolean schedule = false;
        synchronized (lock) {
            if (inline && drainer == null) {
                if (entries.isEmpty()) {
                    return true;
                }
            } else {
                entries.add(new Send(packet, listener, flush));
                schedule = claimSchedule();
                inline = false;
            }
        }
        if (inline) {
            drain();
            return true;
        }
        if (schedule) {
            server.execute(this::drainScheduled);
        } else if (server.isStopped()) {
            drain(); // a task queued just before the stop may never run
        }
        return false;
    }

    /**
     * A {@code disconnect} of the listener. Returns true when the caller must run {@code original}
     * now (the server thread, with everything queued before already sent), false when it was
     * queued.
     */
    public boolean disconnect(DisconnectionDetails details, Operation<Void> original) {
        boolean onServer = server.isSameThread();
        boolean stopped = server.isStopped();
        boolean schedule = false;
        boolean fallback = false;
        synchronized (lock) {
            if (onServer && drainer == null) {
                onServer = true;
            } else {
                onServer = false;
                entries.add(new Disconnect(details, original));
                pendingDisconnects++;
                schedule = claimSchedule();
                if (!server.isSameThread() && !stopped && !fallbackArmed) {
                    fallbackArmed = true;
                    fallbackDetails = details;
                    fallback = true;
                }
            }
        }
        if (onServer) {
            drain();
            return true;
        }
        if (stopped) {
            drain();
            return false;
        }
        if (schedule) {
            server.execute(this::drainScheduled);
        }
        if (fallback) {
            armFallback();
        }
        return false;
    }

    /** Under lock: whether the caller has to submit a drain task. */
    private boolean claimSchedule() {
        if (scheduled || drainer != null) {
            return false;
        }
        scheduled = true;
        return true;
    }

    private void drainScheduled() {
        synchronized (lock) {
            scheduled = false;
        }
        drain();
    }

    /** Sends everything queued, in order; does nothing while another drain runs. */
    private void drain() {
        synchronized (lock) {
            if (drainer != null) {
                return;
            }
            drainer = Thread.currentThread();
        }
        boolean released = false;
        try {
            for (; ; ) {
                Entry entry;
                synchronized (lock) {
                    entry = entries.poll();
                    if (entry == null) {
                        drainer = null;
                        released = true;
                        return;
                    }
                }
                if (entry instanceof Send send) {
                    write(send);
                } else {
                    kick((Disconnect) entry);
                }
            }
        } finally {
            if (!released) {
                synchronized (lock) {
                    drainer = null;
                }
            }
        }
    }

    private void write(Send entry) {
        // The drop paths below never call PacketSendListener#onFailure: vanilla does not either
        // for a send on a closed channel, so the omission is deliberate and matches it.
        if (!connection.isConnected()) {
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
            connection.send(entry.packet(), entry.listener(), entry.flush());
        } catch (Throwable t) {
            // The caller returned long ago; the failure must not reach the server's task loop.
            LOGGER.warn(
                    "A deferred configuration packet of {} ({}) could not be sent",
                    connection.getRemoteAddress(),
                    entry.packet().getClass().getName(),
                    t);
        }
    }

    private void kick(Disconnect entry) {
        try {
            entry.original().call(entry.details());
        } catch (Throwable t) {
            LOGGER.warn(
                    "The deferred disconnect of {} failed; closing the connection",
                    connection.getRemoteAddress(),
                    t);
            connection.disconnect(entry.details());
            return;
        }
        // Another injection cancelled the kick: the connection stays usable.
        if (connection.isConnected() && connection.channel().config().isAutoRead()) {
            synchronized (lock) {
                pendingDisconnects--;
                fallbackArmed = false;
            }
        }
    }

    // The runnables given to the event loop capture only this queue: ProtocolLib inspects the
    // fields of each one and treats a field typed as Packet or a supertype as an outbound packet.
    private void armFallback() {
        if (connection.channel() == null) {
            return;
        }
        try {
            connection
                    .channel()
                    .eventLoop()
                    .schedule(this::fallbackCheck, FALLBACK_SECONDS, TimeUnit.SECONDS);
        } catch (RuntimeException rejected) {
            fallbackCheck();
        }
    }

    /** Event loop: the server thread did not take the queued kick in time. */
    private void fallbackCheck() {
        if (server.isStopped()) {
            drain();
            return;
        }
        for (; ; ) {
            Entry head;
            synchronized (lock) {
                if (entries.stream().noneMatch(Disconnect.class::isInstance)) {
                    return; // the server thread took it
                }
                head = entries.peek();
                if (head instanceof Send) {
                    entries.poll();
                }
            }
            if (head instanceof Send send) {
                write(send);
            } else {
                break; // the entry stays queued, so that other injections still see the kick
            }
        }
        DisconnectionDetails details = fallbackDetails;
        LOGGER.warn(
                "The server thread did not disconnect {} within {} s; closing the connection from"
                        + " the network thread",
                connection.getRemoteAddress(),
                FALLBACK_SECONDS);
        connection.send(
                new ClientboundDisconnectPacket(details.reason()),
                PacketSendListener.thenRun(() -> connection.disconnect(details)));
        connection.setReadOnly();
        connection
                .channel()
                .eventLoop()
                .schedule(this::forceClose, FORCE_CLOSE_SECONDS, TimeUnit.SECONDS);
    }

    /** Event loop: a client, or a listener that dropped the send listener, did not close. */
    private void forceClose() {
        connection.disconnect(fallbackDetails);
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
}
