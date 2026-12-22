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
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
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
 * and closes (ADR-018 E.2 item 3). Every kick has its own check, and a queue is bypassed once.
 *
 * <p>A kick that another mod cancels clears the pending state; a configuration task whose start was
 * skipped meanwhile is then started (E.12). Inbound packets dropped while the kick waited are not
 * replayed.
 *
 * <p>This is the state; the injections are {@code ConfigSendOrderMixin} and {@code
 * ConfigDisconnectPendingMixin}. It is not a pipeline handler. One queue belongs to one listener
 * instance, so a reconfiguration (a new listener) starts with a clean one. The lock is never held
 * during a send or a call of {@code original}.
 */
public final class ConfigSendQueue {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /** A scheduled drain sends this many entries and then yields to the other tasks. */
    static final int DRAIN_BUDGET = 256;

    /** A connection with this many entries waiting is closed (ADR-018 E.4). */
    static final int QUEUE_LIMIT = 8192;

    static final long FALLBACK_SECONDS = 5;
    static final long FORCE_CLOSE_SECONDS = 1;

    /** The calls on the server that the queue makes; a seam for the tests. */
    interface ServerThreads {
        boolean isSameThread();

        boolean isStopped();

        /** Runs {@code task} on the server thread; inline once the server stopped. */
        void execute(Runnable task);

        /** Adds {@code task} to the server's task queue, also when called on the server thread. */
        void later(Runnable task);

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

                @Override
                public void later(Runnable task) {
                    server.tell(new TickTask(server.getTickCount(), task));
                }
            };
        }
    }

    private interface Entry {}

    /** Outbound state of a pipeline whose encoder is the unconfigured placeholder. */
    private static final Object UNCONFIGURED = new Object();

    /** Outbound state of a pipeline with neither an encoder nor the placeholder. */
    private static final Object UNREADABLE = new Object();

    /**
     * One deferred send: the arguments of the {@code Connection#send} call that was skipped, and
     * the outbound state at the time it was made (a {@link ConnectionProtocol} or a marker).
     */
    private record Send(Packet<?> packet, PacketSendListener listener, boolean flush, Object phase)
            implements Entry {}

    /** One deferred kick: the reason and the wrapped {@code disconnect} of the listener. */
    private record Disconnect(DisconnectionDetails details, Operation<Void> original)
            implements Entry {}

    private final Connection connection;
    private final ServerThreads server;
    // Starts the listener's next configuration task, if it has none; runs on the event loop.
    private final Runnable resumeTaskStart;

    private final Object lock = new Object();
    // Guarded by lock.
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    // Guarded by lock: the thread that is sending the entries, or null.
    private Thread drainer;
    // Guarded by lock: a drain task is waiting on the server's task queue.
    private boolean scheduled;
    // Guarded by lock: the event loop took over from a stalled server thread.
    private boolean bypassed;
    // Guarded by lock: a task start was skipped because a kick was pending.
    private boolean skippedStart;
    // Guarded by lock: the queue limit was hit and the connection is being closed.
    private boolean overflowed;
    // Written under lock; disconnects that are queued or were carried out.
    private volatile int pendingDisconnects;

    public ConfigSendQueue(
            Connection connection, MinecraftServer server, Runnable resumeTaskStart) {
        this(connection, ServerThreads.of(server), resumeTaskStart);
    }

    ConfigSendQueue(Connection connection, ServerThreads server, Runnable resumeTaskStart) {
        this.connection = connection;
        this.server = server;
        this.resumeTaskStart = resumeTaskStart;
    }

    /**
     * Whether a kick is queued or was carried out from this queue: the listener then accepts no
     * more messages, exactly as with the channel NeoForge would have closed (ADR-018 E.2 item 4).
     */
    public boolean disconnectPending() {
        return pendingDisconnects > 0;
    }

    /**
     * The listener is about to start its next task. False when no kick is pending; otherwise the
     * skipped start is recorded, to be made up if the kick is cancelled, and true is returned.
     */
    public boolean skipTaskStart() {
        synchronized (lock) {
            if (pendingDisconnects == 0) {
                return false;
            }
            skippedStart = true;
            return true;
        }
    }

    /**
     * A send on the listener. Returns true when the caller must make it now (the server thread,
     * with everything queued before already sent), false when it was queued.
     */
    public boolean send(Packet<?> packet, PacketSendListener listener, boolean flush) {
        boolean inline = server.isSameThread() || server.isStopped();
        Object phase = outboundPhase();
        boolean schedule = false;
        boolean overflow = false;
        synchronized (lock) {
            if (inline && drainer == null) {
                if (entries.isEmpty()) {
                    return true;
                }
            } else {
                if (overflowed) {
                    return false;
                }
                if (entries.size() >= QUEUE_LIMIT) {
                    overflowed = true;
                    overflow = true;
                } else {
                    entries.add(new Send(packet, listener, flush, phase));
                    schedule = claimSchedule();
                }
                inline = false;
            }
        }
        if (overflow) {
            closeOverflowed();
            return false;
        }
        if (inline) {
            drain(Integer.MAX_VALUE);
            return true;
        }
        if (schedule) {
            server.execute(this::drainScheduled);
        } else if (server.isStopped()) {
            drain(Integer.MAX_VALUE); // a task queued just before the stop may never run
        }
        return false;
    }

    private void closeOverflowed() {
        LOGGER.warn(
                "Closing {}: {} configuration packets are waiting to be sent",
                connection.getRemoteAddress(),
                QUEUE_LIMIT);
        connection.disconnect(Component.literal("Too many configuration packets waiting"));
    }

    /**
     * A {@code disconnect} of the listener. Returns true when the caller must run {@code original}
     * now (the server thread, with everything queued before already sent), false when it was
     * queued.
     */
    public boolean disconnect(DisconnectionDetails details, Operation<Void> original) {
        boolean onServer = server.isSameThread();
        boolean stopped = server.isStopped();
        Disconnect kick;
        boolean schedule;
        synchronized (lock) {
            if (onServer && drainer == null) {
                kick = null;
                schedule = false;
            } else {
                kick = new Disconnect(details, original);
                entries.add(kick);
                pendingDisconnects++;
                schedule = claimSchedule();
            }
        }
        if (kick == null) {
            drain(Integer.MAX_VALUE);
            return true;
        }
        if (stopped) {
            drain(Integer.MAX_VALUE);
            return false;
        }
        if (schedule) {
            server.execute(this::drainScheduled);
        }
        if (!onServer) {
            armFallback(kick);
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
        // On a stopped server a task added to the queue never runs: finish now.
        drain(server.isStopped() ? Integer.MAX_VALUE : DRAIN_BUDGET);
    }

    /**
     * Sends what is queued, in order, up to {@code budget} entries (the rest is rescheduled); does
     * nothing while another drain runs.
     */
    private void drain(int budget) {
        synchronized (lock) {
            if (drainer != null) {
                return;
            }
            drainer = Thread.currentThread();
        }
        boolean released = false;
        boolean yield = false;
        try {
            for (int done = 0; ; done++) {
                Entry entry;
                synchronized (lock) {
                    entry = done < budget ? entries.poll() : null;
                    if (entry == null) {
                        drainer = null;
                        released = true;
                        yield = !entries.isEmpty() && !scheduled;
                        scheduled |= yield;
                        break;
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
        if (yield) {
            server.later(this::drainScheduled);
        }
    }

    private void write(Send entry) {
        // The drop paths below never call PacketSendListener#onFailure: vanilla does not either
        // for a send on a closed channel, so the omission is deliberate and matches it.
        if (!connection.isConnected()) {
            return; // the connection closed before the drain: nothing to say
        }
        Object now = outboundPhase();
        if (now != UNREADABLE
                && (now == UNCONFIGURED || (entry.phase() != UNREADABLE && now != entry.phase()))) {
            LOGGER.warn(
                    "Dropped a deferred configuration packet of {} ({}): the outbound protocol"
                            + " changed or is not set up, so it cannot be encoded",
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
            boolean resume;
            synchronized (lock) {
                pendingDisconnects--;
                resume = pendingDisconnects == 0 && skippedStart;
                if (resume) {
                    skippedStart = false;
                }
            }
            LOGGER.warn(
                    "The disconnect of {} was cancelled by another mod; packets that arrived while"
                            + " it waited were dropped and are not replayed",
                    connection.getRemoteAddress());
            if (resume) {
                connection.channel().eventLoop().execute(resumeTaskStart);
            }
        }
    }

    // The runnables given to the event loop capture this queue, a kick or its details, never a
    // field typed Packet or Object: ProtocolLib inspects the fields of each one and treats such a
    // field as an outbound packet.
    private void armFallback(Disconnect kick) {
        if (connection.channel() == null) {
            return;
        }
        try {
            connection
                    .channel()
                    .eventLoop()
                    .schedule(() -> fallbackCheck(kick), FALLBACK_SECONDS, TimeUnit.SECONDS);
        } catch (RuntimeException rejected) {
            fallbackCheck(kick);
        }
    }

    /** Event loop: the server thread did not take this kick in time. */
    private void fallbackCheck(Disconnect kick) {
        if (server.isStopped()) {
            drain(Integer.MAX_VALUE);
            return;
        }
        if (!connection.isConnected()) {
            return; // the client left while the kick waited: nothing to close, nothing to say
        }
        Disconnect first;
        for (; ; ) {
            Entry head;
            synchronized (lock) {
                // By identity: a record compares by value.
                if (bypassed || entries.stream().noneMatch(entry -> entry == kick)) {
                    return; // the server thread took it
                }
                head = entries.peek();
                if (head instanceof Send) {
                    entries.poll();
                } else {
                    bypassed = true;
                }
            }
            if (head instanceof Send send) {
                write(send);
            } else {
                // The entry stays queued, so that other injections still see the kick.
                first = (Disconnect) head;
                break;
            }
        }
        DisconnectionDetails details = first.details();
        LOGGER.warn(
                "The server thread did not disconnect {} within {} s; closing the connection from"
                        + " the network thread",
                connection.getRemoteAddress(),
                FALLBACK_SECONDS);
        connection.send(
                new ClientboundDisconnectPacket(details.reason()),
                PacketSendListener.thenRun(() -> connection.disconnect(details)));
        connection.setReadOnly();
        // A client, or a listener that dropped the send listener, may not close.
        connection
                .channel()
                .eventLoop()
                .schedule(
                        () -> connection.disconnect(details),
                        FORCE_CLOSE_SECONDS,
                        TimeUnit.SECONDS);
    }

    /**
     * {@code Connection} keeps no field for the outbound protocol; the encoder of the pipeline is
     * the authority (a read-only lookup, no handler is touched). After the terminal packet of a
     * phase the encoder is the unconfigured placeholder until the next protocol is set up, and
     * writing to that placeholder throws and kicks the player.
     */
    private Object outboundPhase() {
        if (connection.channel() == null) {
            return UNREADABLE;
        }
        Object encoder = connection.channel().pipeline().get("encoder");
        if (encoder instanceof PacketEncoder<?> packetEncoder) {
            return packetEncoder.getProtocolInfo().id();
        }
        return connection.channel().pipeline().get("outbound_config") != null
                ? UNCONFIGURED
                : UNREADABLE;
    }
}
