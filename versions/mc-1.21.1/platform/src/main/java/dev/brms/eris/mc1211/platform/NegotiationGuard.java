// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Detect and warn (ADR-018 decision 3, D2): NeoForge negotiates mod payloads during the
 * CONFIGURATION phase, and a plugin with the NMS grant that edits or cancels those payloads (a
 * ProtocolLib listener on {@code CUSTOM_PAYLOAD}) can stall or break a modded login. When a
 * connection is still in CONFIGURATION {@value #THRESHOLD_SECONDS} seconds after it began, and a
 * plugin holds the grant, this logs one WARN naming the connection, the phase and those plugins.
 *
 * <p>It changes nothing: no payload is hidden, altered or delayed (decided by the owner, ADR-018
 * Q1), no handler is added to the pipeline, and no task is registered with NeoForge. It is armed
 * only when plugins with the grant run ({@link #arm}); otherwise every hook is one volatile read.
 *
 * <p>Coverage: NeoForge fires {@code RegisterConfigurationTasksEvent} after the client's pong to
 * its opening ping, so a stall before that (the {@code neoforge:network} query round trip, a
 * cancelled pong) does not start the clock. It fires again when a joined player goes back to
 * CONFIGURATION (reconfiguration) but {@code PlayerLoggedInEvent} does not, so the entry also ends
 * when the connection's packet listener is no longer the configuration one.
 */
public final class NegotiationGuard {

    /** Below the vanilla login timeout; the owner-approved default of ADR-018 D2. */
    static final long THRESHOLD_SECONDS = 30;

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");
    private static final long CHECK_EVERY_TICKS = 20;

    private static volatile Supplier<List<String>> plugins;
    private static final NegotiationWatch<Connection> WATCH = new NegotiationWatch<>();

    private NegotiationGuard() {}

    /**
     * Arms the guard. {@code grantedPlugins} returns the names of the enabled plugins that hold the
     * NMS grant (the ones that can see {@code io.netty} and so can add pipeline handlers).
     */
    static void arm(Supplier<List<String>> grantedPlugins) {
        plugins = grantedPlugins;
        NegotiationGuardState.set(true);
    }

    /** Disarms the guard and forgets every connection. */
    static void disarm() {
        NegotiationGuardState.set(false);
        ConfigPongHold.clear();
        plugins = null;
        WATCH.clear();
    }

    /** Mod bus: a connection starts CONFIGURATION. Registers no task. */
    static void onRegisterConfigurationTasks(RegisterConfigurationTasksEvent event) {
        if (plugins == null) {
            return;
        }
        Connection connection = event.getListener().getConnection();
        WATCH.begin(connection, String.valueOf(connection.getRemoteAddress()), System.nanoTime());
    }

    /** Game bus: the player is placed in the world, so CONFIGURATION is over. */
    static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (plugins == null || WATCH.isEmpty()) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player && player.connection != null) {
            WATCH.finish(player.connection.getConnection());
        }
    }

    /** Game bus: once a second, report the connections that are still negotiating. */
    static void onServerTick(ServerTickEvent.Post event) {
        Supplier<List<String>> granted = plugins;
        if (granted == null
                || WATCH.isEmpty()
                || event.getServer().getTickCount() % CHECK_EVERY_TICKS != 0) {
            return;
        }
        report(System.nanoTime(), granted, LOGGER::warn);
    }

    /** Reports every connection over the threshold; separate from the tick hook for the tests. */
    static void report(
            long nowNanos,
            Supplier<List<String>> granted,
            java.util.function.Consumer<String> sink) {
        for (NegotiationWatch.Stalled<Connection> stalled :
                WATCH.stalled(
                        nowNanos,
                        TimeUnit.SECONDS.toNanos(THRESHOLD_SECONDS),
                        NegotiationGuard::negotiationOver)) {
            List<String> names = granted.get();
            if (names.isEmpty()) {
                continue;
            }
            sink.accept(message(stalled.label(), stalled.elapsedNanos(), names, stalled.key()));
        }
    }

    /**
     * The connection left CONFIGURATION: it closed, or its packet listener is no longer the
     * configuration one. Verified in the NeoForge 21.1.268 patches: the event is posted by {@code
     * ServerConfigurationPacketListenerImpl.addOptionalTasks}, reached from {@code handlePong}
     * (patch of that class), so on the listener that {@code Connection.setupInboundProtocol}
     * installed first ({@code ServerGamePacketListenerImpl.handleConfigurationAcknowledged} does it
     * with the new listener for a reconfiguration); the entry is therefore never gone at creation.
     * {@code handleConfigurationFinished} then installs the game listener, which ends the entry.
     */
    private static boolean negotiationOver(Connection connection) {
        return !connection.isConnected()
                || !(connection.getPacketListener()
                        instanceof
                        net.minecraft.server.network.ServerConfigurationPacketListenerImpl);
    }

    static String message(
            String connection, long elapsedNanos, List<String> plugins, Connection key) {
        StringBuilder text =
                new StringBuilder("Connection ")
                        .append(connection)
                        .append(" has been in the CONFIGURATION phase for ")
                        .append(TimeUnit.NANOSECONDS.toSeconds(elapsedNanos))
                        .append(
                                " s and has not finished. Plugins with the NMS grant can handle its packets: ")
                        .append(plugins);
        if (key != null && key.channel() != null) {
            List<String> handlers =
                    key.channel().pipeline().names().stream()
                            .filter(name -> name.startsWith("protocol_lib"))
                            .toList();
            if (!handlers.isEmpty()) {
                text.append("; ProtocolLib handlers on the connection: ").append(handlers);
            }
        }
        return text.append(
                        ". NeoForge negotiates mod payloads in this phase, so a plugin that"
                                + " cancels or edits custom payloads can stall a modded login"
                                + " (ADR-018).")
                .toString();
    }
}
