// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.messaging;

import dev.brms.eris.mc1211.platform.PlatformHooks;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The platform side of plugin messaging (ADR-037): which channels plugins use, which channels each
 * client registered, and the raw codec NeoForge asks for. The Mixins call only this class; the
 * bridge ({@code McPluginMessaging}) installs the {@link Sink} that reaches plugin code.
 *
 * <p>Everything starts at {@link PlatformHooks#MESSAGING}, which is on only while the plugin bridge
 * is open: a server without plugins runs none of it. While it is on, the client's registrations are
 * tracked for every connection (a plugin that only sends needs them for the send gate, as on
 * Paper); the codec lookup stays a map miss until a plugin listens on or sends on a channel.
 *
 * <p>A channel is served only if NeoForge has no registration for it and it is not built in ({@link
 * #reserved}). Registrations are captured from {@code NetworkRegistry#register}, because NeoForge
 * has no public "is this id registered" query and asking {@code getCodec} logs a WARN per
 * unregistered id and message. A mod therefore always wins a channel, by construction.
 */
public final class PluginChannels {

    /** Paper's serverbound limit ({@code DiscardedPayload.codec}). */
    public static final int MAX_INBOUND = 32767;

    /** Paper's clientbound limit. */
    public static final int MAX_OUTBOUND = 1048576;

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /** The registered channels of one client, an immutable {@code Set<String>} of wire ids. */
    private static final AttributeKey<Set<String>> CLIENT_CHANNELS =
            AttributeKey.valueOf("eris:plugin_channels");

    /** Where messages and registration changes go; set by the bridge, cleared when it closes. */
    public interface Sink {
        /** A message arrived (server thread). */
        void inbound(ServerPlayer player, String channel, byte[] data);

        /** A client registered or unregistered one channel (server thread). */
        void channelChange(ServerPlayer player, String channel, boolean registered);
    }

    private static final Set<ResourceLocation> MOD_OWNED = ConcurrentHashMap.newKeySet();
    private static final Map<ResourceLocation, ErisRawPayload.Codec> CODECS =
            new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> SENT = ConcurrentHashMap.newKeySet();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    private static final Object LOCK = new Object();

    private static volatile Set<ResourceLocation> incoming = Set.of();
    private static volatile boolean watching;
    private static volatile Sink sink;

    private PluginChannels() {}

    // --- State owned by the bridge --------------------------------------------------------

    /**
     * Installs the bridge's sink. Only one bridge serves the game (the one {@code PluginService}
     * opens); a second bridge, which tests build, does not take the sink from it.
     */
    public static boolean install(Sink newSink) {
        synchronized (LOCK) {
            if (sink != null) {
                return false;
            }
            sink = newSink;
            refresh();
            return true;
        }
    }

    /** Removes {@code owner}'s sink and every channel; another bridge's sink is left alone. */
    public static void release(Sink owner) {
        synchronized (LOCK) {
            if (sink != owner) {
                return;
            }
            sink = null;
            incoming = Set.of();
            watching = false;
            CODECS.clear();
            SENT.clear();
            WARNED.clear();
            refresh();
        }
    }

    /** Whether a plugin subscribed to the registration changes. */
    public static void watching(boolean on) {
        synchronized (LOCK) {
            watching = on;
            refresh();
        }
    }

    /**
     * Replaces the channels plugins listen on (ADR-037 decision 2). Wire ids that are invalid or
     * reserved are ignored; the ignored ids are returned so the caller can log them.
     */
    public static List<String> updateIncoming(Set<String> channels) {
        List<String> ignored = new ArrayList<>();
        Set<ResourceLocation> accepted = new HashSet<>();
        for (String channel : channels) {
            ResourceLocation id = ResourceLocation.tryParse(channel);
            if (id == null || reserved(id)) {
                ignored.add(channel);
                if (WARNED.add(channel)) {
                    // The binding warns with the plugin's name (isReserved); the platform cannot.
                    LOGGER.debug(
                            "The plugin channel {} is owned by a mod or the game, or is not a valid"
                                    + " id; it is not served",
                            channel);
                }
                continue;
            }
            accepted.add(id);
        }
        synchronized (LOCK) {
            for (ResourceLocation id : accepted) {
                CODECS.computeIfAbsent(id, ErisRawPayload.Codec::new);
            }
            CODECS.keySet().removeIf(id -> !accepted.contains(id) && !SENT.contains(id));
            incoming = Set.copyOf(accepted);
            refresh();
        }
        return ignored;
    }

    private static void refresh() {
        PlatformHooks.MESSAGING.setActive(sink != null);
    }

    // --- Channel ownership ----------------------------------------------------------------

    /**
     * Records a channel a mod registered with NeoForge (tail of {@code NetworkRegistry#register}).
     */
    public static void modRegistered(ResourceLocation id) {
        MOD_OWNED.add(id);
    }

    /**
     * Whether NeoForge or the game owns {@code id}: the {@code minecraft} and {@code neoforge}
     * namespaces (NeoForge's built-in payloads are not all listed by {@code
     * getInitialListeningChannels}), a built-in negotiation payload or a mod registration.
     */
    public static boolean reserved(ResourceLocation id) {
        String namespace = id.getNamespace();
        return "minecraft".equals(namespace)
                || "neoforge".equals(namespace)
                || MOD_OWNED.contains(id)
                || NetworkRegistry.getInitialListeningChannels(PacketFlow.SERVERBOUND).contains(id);
    }

    // --- Codec lookup (the getCodec wrapper) ----------------------------------------------

    /**
     * The raw codec for {@code id} when plugin messaging serves it, otherwise {@code null} and the
     * caller runs NeoForge's own lookup. Serverbound: only channels in the incoming set, PLAY phase
     * only. Clientbound: only channels a plugin sent on or listens on.
     */
    public static StreamCodec<? super FriendlyByteBuf, ? extends CustomPacketPayload> codecFor(
            ResourceLocation id, ConnectionProtocol protocol, PacketFlow flow) {
        if (protocol != ConnectionProtocol.PLAY || CODECS.isEmpty()) {
            return null;
        }
        if (flow == PacketFlow.SERVERBOUND && !incoming.contains(id)) {
            return null;
        }
        ErisRawPayload.Codec codec = CODECS.get(id);
        if (codec == null || reserved(id)) {
            return null;
        }
        return codec;
    }

    // --- Inbound ---------------------------------------------------------------------------

    /**
     * A decoded raw payload reached the listener, on the network thread. The delivery is queued to
     * the server thread; a message over the limit is dropped with one WARN per player and channel,
     * never a disconnect.
     */
    public static void inbound(ServerGamePacketListenerImpl listener, ErisRawPayload raw) {
        Sink target = sink;
        ServerPlayer player = listener.player;
        if (target == null || player == null) {
            return;
        }
        if (raw.data() == null) {
            if (WARNED.add(player.getUUID() + "|" + raw.id())) {
                LOGGER.warn(
                        "Dropped a plugin message from {} on {}: more than {} bytes",
                        player.getGameProfile().getName(),
                        raw.id(),
                        MAX_INBOUND);
            }
            return;
        }
        String channel = raw.id().toString();
        byte[] data = raw.data();
        player.server.execute(() -> {
            if (listener.getConnection().isConnected()) {
                target.inbound(player, channel, data);
            }
        });
    }

    // --- Per-connection channel sets -------------------------------------------------------

    /** The channels a client registered, an immutable snapshot, empty when none. */
    public static Set<String> clientChannels(Connection connection) {
        Channel channel = connection.channel();
        Set<String> known = channel == null ? null : channel.attr(CLIENT_CHANNELS).get();
        return known == null ? Set.of() : known;
    }

    /**
     * A {@code minecraft:register} or {@code minecraft:unregister} was handled by NeoForge, on the
     * network thread. Tracks both phases; the change is delivered to plugins only in PLAY, where a
     * player exists.
     */
    public static void clientRegistered(
            Connection connection, java.util.Collection<ResourceLocation> ids, boolean registered) {
        Channel channel = connection.channel();
        if (channel == null || ids.isEmpty()) {
            return;
        }
        Set<String> before = clientChannels(connection);
        Set<String> after = new HashSet<>(before);
        List<String> changed = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            String name = id.toString();
            if (registered ? after.add(name) : after.remove(name)) {
                changed.add(name);
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        channel.attr(CLIENT_CHANNELS).set(Set.copyOf(after));
        Sink target = sink;
        if (target != null
                && watching
                && connection.getPacketListener() instanceof ServerGamePacketListenerImpl game) {
            ServerPlayer player = game.player;
            player.server.execute(() -> {
                if (game.getConnection().isConnected()) {
                    for (String name : changed) {
                        target.channelChange(player, name, registered);
                    }
                }
            });
        }
    }

    // --- Outbound --------------------------------------------------------------------------

    /**
     * Sends one plugin message (ADR-037 decision 2.5). Callable from any thread: the gate reads
     * immutable snapshots and the connection hops to the network thread itself. The answer is a
     * racy snapshot: the client may unregister the channel before the packet is written. Returns
     * false, sending nothing, when the id is invalid, a mod or the game owns it, the client did not
     * register it, or the data exceeds {@link #MAX_OUTBOUND}.
     */
    public static boolean send(ServerPlayer player, String channel, byte[] data) {
        if (player == null || data.length > MAX_OUTBOUND) {
            return false;
        }
        ServerGamePacketListenerImpl listener = player.connection;
        ResourceLocation id = ResourceLocation.tryParse(channel);
        if (listener == null || id == null || reserved(id)) {
            return false;
        }
        Connection connection = listener.getConnection();
        if (!connection.isConnected() || !clientChannels(connection).contains(id.toString())) {
            return false;
        }
        ErisRawPayload.Codec codec = SENT.contains(id) ? CODECS.get(id) : null;
        if (codec == null) {
            synchronized (LOCK) {
                SENT.add(id);
                codec = CODECS.computeIfAbsent(id, ErisRawPayload.Codec::new);
                refresh();
            }
        }
        // The packet is encoded later on the network thread: the caller's array must be copied.
        // Through the listener's send, as Paper does, so the G3 send hook, other mods' injections
        // and packet listeners see it. NeoForge's checkPacket reads a set the network thread
        // writes; a failed check answers false.
        try {
            listener.send(new ClientboundCustomPayloadPacket(codec.create(data.clone())));
        } catch (UnsupportedOperationException refused) {
            return false;
        }
        return true;
    }
}
