// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.messaging;

import dev.brms.eris.mc1211.platform.PlatformHooks;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The platform side of plugin messaging (ADR-037 and its amendment B): which channels plugins use,
 * what each client registered, and when Eris may serve a channel. The Mixins call only this class;
 * the bridge ({@code McPluginMessaging}) installs the {@link Sink} that reaches plugin code.
 *
 * <p>Everything starts at {@link PlatformHooks#MESSAGING}, which is on only while the plugin bridge
 * is open. The one thing not gated on it is writing an {@link ErisRawPayload}, which exists only if
 * a plugin sent it.
 *
 * <p>A mod wins a channel however it registers. Outbound, Eris acts on the payload's class only.
 * Inbound, it serves a raw codec only where the game would discard the message, after the vanilla
 * codecs and {@code NetworkRegistry#getCodec} with every mod's injection returned nothing. Nothing
 * is cached about who owns an id: {@link #owned} asks again every time.
 */
public final class PluginChannels {

    /** Paper's serverbound limit ({@code DiscardedPayload.codec}). */
    public static final int MAX_INBOUND = 32767;

    /** Paper's clientbound limit. */
    public static final int MAX_OUTBOUND = 1048576;

    /** The most register events one run fires (what one Paper client can hold). */
    static final int EVENTS_PER_RUN = 128;

    /** Listening is supported, as on Paper; sending stays refused (ADR-037 amendment B.5). */
    private static final ResourceLocation BRAND = ResourceLocation.withDefaultNamespace("brand");

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private static final AttributeKey<ClientChannels> CLIENT_CHANNELS =
            AttributeKey.valueOf("eris:plugin_channels");

    /** Where messages and registration changes go; set by the bridge, cleared when it closes. */
    public interface Sink {
        /** A message arrived (server thread). */
        void inbound(ServerPlayer player, String channel, byte[] data);

        /** A client registered or unregistered one channel (server thread). */
        void channelChange(ServerPlayer player, String channel, boolean registered);
    }

    private static final Set<ResourceLocation> MOD_OWNED = ConcurrentHashMap.newKeySet();

    /**
     * The ids plugins registered or sent on. It decides log noise and clientbound decoding only,
     * never precedence.
     */
    private static final Set<ResourceLocation> CLAIMED = ConcurrentHashMap.newKeySet();

    private static final Object LOCK = new Object();

    private static volatile Set<ResourceLocation> incoming = Set.of();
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
            PlatformHooks.MESSAGING.setActive(true);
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
            CLAIMED.clear();
            PlatformHooks.MESSAGING.setActive(false);
        }
    }

    /**
     * Replaces the channels plugins listen on (ADR-037 decision 2). Wire ids that are invalid or
     * reserved are ignored ({@code minecraft:brand} is accepted: it can be listened to).
     */
    public static void updateIncoming(Set<String> channels) {
        Set<ResourceLocation> accepted = new HashSet<>();
        for (String channel : channels) {
            ResourceLocation id = ResourceLocation.tryParse(channel);
            if (id == null || (!BRAND.equals(id) && reserved(id))) {
                // The binding warns with the plugin's name (isReserved); the platform cannot.
                LOGGER.debug(
                        "The plugin channel {} is owned by a mod or the game, or is not a valid"
                                + " id; it is not served",
                        channel);
                continue;
            }
            accepted.add(id);
        }
        synchronized (LOCK) {
            for (ResourceLocation id : accepted) {
                if (!BRAND.equals(id)) {
                    CLAIMED.add(id);
                }
            }
            incoming = Set.copyOf(accepted);
        }
    }

    /** The listened channels a joining client is told about: those nobody else owns right now. */
    public static Set<ResourceLocation> announced() {
        Set<ResourceLocation> channels = new HashSet<>();
        for (ResourceLocation id : incoming) {
            if (!owned(id)) {
                channels.add(id);
            }
        }
        return channels;
    }

    // --- Channel ownership ----------------------------------------------------------------

    /**
     * Records a channel a mod registered with NeoForge (tail of {@code NetworkRegistry#register}).
     */
    public static void modRegistered(ResourceLocation id) {
        MOD_OWNED.add(id);
    }

    /**
     * Whether {@code id} is known to belong to NeoForge or the game: the {@code minecraft} and
     * {@code neoforge} namespaces, a built-in payload or a mod registration through {@code
     * register}. A mod may own an id by other means; {@link #owned} asks for that.
     */
    static boolean reserved(ResourceLocation id) {
        String namespace = id.getNamespace();
        return "minecraft".equals(namespace)
                || "neoforge".equals(namespace)
                || MOD_OWNED.contains(id)
                || NetworkRegistry.getInitialListeningChannels(PacketFlow.SERVERBOUND).contains(id);
    }

    /** Whether a plugin used {@code id}: the WARN of the lookup is then noise. */
    public static boolean claimed(ResourceLocation id) {
        return CLAIMED.contains(id);
    }

    /**
     * Whether a mod or the game owns {@code id} right now, for any phase and flow. The claim comes
     * first so that the lookups do not log "No registration"; an owned id drops it again.
     */
    private static boolean owned(ResourceLocation id) {
        if (reserved(id)) {
            return true;
        }
        CLAIMED.add(id);
        boolean owned =
                hasCodec(id, ConnectionProtocol.PLAY)
                        || hasCodec(id, ConnectionProtocol.CONFIGURATION);
        if (owned) {
            CLAIMED.remove(id);
        }
        return owned;
    }

    /** A lookup that throws counts as owned. */
    private static boolean hasCodec(ResourceLocation id, ConnectionProtocol protocol) {
        try {
            return NetworkRegistry.getCodec(id, protocol, PacketFlow.SERVERBOUND) != null
                    || NetworkRegistry.getCodec(id, protocol, PacketFlow.CLIENTBOUND) != null;
        } catch (RuntimeException failure) {
            LOGGER.debug("The codec lookup of {} failed; the channel is left alone", id, failure);
            return true;
        }
    }

    /**
     * Whether a plugin that listens on {@code channel} would be ignored (ADR-037 amendment B). A
     * diagnostic at registration time, not the guarantee. {@code minecraft:brand} is not reserved.
     */
    public static boolean isReserved(String channel) {
        ResourceLocation id = ResourceLocation.tryParse(channel);
        if (id == null) {
            return true;
        }
        return !BRAND.equals(id) && owned(id);
    }

    // --- Decoding (CustomPayloadCodecMixin) -------------------------------------------------

    /**
     * The codec to use where the game would discard a custom payload: {@code discard} unless plugin
     * messaging serves the id. PLAY only and never a reserved id; serverbound, a listened channel;
     * clientbound, a claimed one (a tool with an NMS grant may clone a packet through its codec).
     */
    @SuppressWarnings("unchecked")
    public static StreamCodec<?, ?> codecFor(
            ResourceLocation id,
            ConnectionProtocol protocol,
            PacketFlow flow,
            StreamCodec<?, ?> discard) {
        if (protocol != ConnectionProtocol.PLAY) {
            return discard;
        }
        boolean serverbound = flow == PacketFlow.SERVERBOUND;
        if (!(serverbound ? incoming : CLAIMED).contains(id) || reserved(id)) {
            return discard;
        }
        return new ErisRawPayload.Codec(
                id,
                serverbound ? MAX_INBOUND : MAX_OUTBOUND,
                (StreamCodec<FriendlyByteBuf, CustomPacketPayload>) discard);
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
        byte[] data = raw.data();
        if (data == null) {
            ClientChannels state = state(listener.getConnection());
            if (state != null && state.oversized.add(raw.id())) {
                LOGGER.warn(
                        "Dropped a plugin message from {} on {}: more than {} bytes",
                        player.getGameProfile().getName(),
                        raw.id(),
                        MAX_INBOUND);
            }
            return;
        }
        String channel = raw.id().toString();
        player.server.execute(() -> {
            if (listener.getConnection().isConnected()) {
                // Resolved when the task runs: a respawn replaces the player.
                target.inbound(listener.player, channel, data);
            }
        });
    }

    /**
     * The client announced its brand (network thread). It arrives in CONFIGURATION, before there is
     * a player, so it is kept on the connection and delivered by {@link #reconcile}.
     */
    public static void brand(ServerCommonPacketListenerImpl listener, String brand) {
        Connection connection = listener.getConnection();
        ClientChannels state = state(connection);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.brand = brand;
            schedule(connection, state);
        }
    }

    // --- Per-connection channel sets -------------------------------------------------------

    private static ClientChannels state(Connection connection) {
        Channel channel = connection.channel();
        if (channel == null) {
            return null;
        }
        var attribute = channel.attr(CLIENT_CHANNELS);
        ClientChannels known = attribute.get();
        if (known != null) {
            return known;
        }
        ClientChannels created = new ClientChannels();
        ClientChannels raced = attribute.setIfAbsent(created);
        return raced != null ? raced : created;
    }

    private static ClientChannels known(Connection connection) {
        Channel channel = connection.channel();
        return channel == null ? null : channel.attr(CLIENT_CHANNELS).get();
    }

    /** The channels a client registered, a copy, empty when none. */
    public static Set<String> clientChannels(Connection connection) {
        ClientChannels state = known(connection);
        if (state == null) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        for (ResourceLocation id : state.held) {
            names.add(id.toString());
        }
        return java.util.Collections.unmodifiableSet(names);
    }

    /**
     * A {@code minecraft:register} or {@code minecraft:unregister} was handled by NeoForge, on the
     * network thread. Tracks both phases; the cost is the ids in the packet, not the ids held.
     */
    public static void clientRegistered(
            Connection connection, Collection<ResourceLocation> ids, boolean registered) {
        if (ids.isEmpty()) {
            return;
        }
        ClientChannels state = state(connection);
        if (state == null) {
            return;
        }
        synchronized (state) {
            for (ResourceLocation id : ids) {
                if (registered ? state.held.add(id) : state.held.remove(id)) {
                    // A second change of one id before the main thread looked cancels the first.
                    if (!state.dirty.add(id)) {
                        state.dirty.remove(id);
                    }
                }
            }
            if (!state.dirty.isEmpty()) {
                schedule(connection, state);
            }
        }
    }

    /** The player of {@code connection} joined (server thread): report what arrived before. */
    public static void join(ServerPlayer player) {
        Connection connection = player.connection.getConnection();
        ClientChannels state = state(connection);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.server = player.server;
        }
        reconcile(connection);
    }

    /** At most one task per connection is pending. Called with the state's lock held. */
    private static void schedule(Connection connection, ClientChannels state) {
        MinecraftServer server = state.server;
        if (server == null || state.scheduled) {
            return;
        }
        state.scheduled = true;
        // Always queued, never "execute", which runs inline on the server thread outside a task.
        server.tell(new TickTask(server.getTickCount(), () -> reconcile(connection)));
    }

    /**
     * The only emitter of register events and brand deliveries (server thread). It fires at most
     * {@link #EVENTS_PER_RUN} events and queues itself again for the rest. The changes are cleared
     * whether or not a plugin listens, so a later subscriber gets no backlog.
     */
    public static void reconcile(Connection connection) {
        ClientChannels state = known(connection);
        if (state == null) {
            return;
        }
        List<ResourceLocation> changed = new ArrayList<>();
        List<Boolean> registered = new ArrayList<>();
        String brand;
        ServerPlayer player;
        synchronized (state) {
            state.scheduled = false;
            if (state.server == null
                    || !(connection.getPacketListener()
                            instanceof ServerGamePacketListenerImpl game)
                    || !connection.isConnected()) {
                return;
            }
            player = game.player;
            Iterator<ResourceLocation> pending = state.dirty.iterator();
            while (changed.size() < EVENTS_PER_RUN && pending.hasNext()) {
                ResourceLocation id = pending.next();
                pending.remove();
                changed.add(id);
                registered.add(state.held.contains(id));
            }
            brand = state.brand;
            state.brand = null;
            if (!state.dirty.isEmpty()) {
                schedule(connection, state);
            }
        }
        Sink target = sink;
        if (target == null) {
            return;
        }
        if (brand != null && incoming.contains(BRAND)) {
            target.inbound(player, BRAND.toString(), encodeBrand(brand));
        }
        for (int i = 0; i < changed.size(); i++) {
            target.channelChange(player, changed.get(i).toString(), registered.get(i));
        }
    }

    /** The brand as the client wrote it: a length-prefixed string. */
    private static byte[] encodeBrand(String brand) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeUtf(brand);
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            return data;
        } finally {
            buf.release();
        }
    }

    // --- Outbound --------------------------------------------------------------------------

    /**
     * Sends one plugin message (ADR-037 decision 2.5). Callable from any thread: the gate reads a
     * concurrent set and the connection hops to the network thread itself. The answer is a racy
     * snapshot: the client may unregister the channel before the packet is written. Returns false,
     * sending nothing, when the id is invalid, a mod or the game owns it, the client did not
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
        ClientChannels state = known(connection);
        if (!connection.isConnected() || state == null || !state.held.contains(id)) {
            return false;
        }
        // Asked on every message, so a mod that arrives late also wins outbound.
        CLAIMED.add(id);
        if (hasCodec(id, ConnectionProtocol.PLAY)) {
            CLAIMED.remove(id);
            return false;
        }
        // The packet is encoded later on the network thread: the caller's array must be copied.
        // Through the listener's send, as Paper does, so the G3 send hook, other mods' injections
        // and packet listeners see it. NeoForge's checkPacket reads a set the network thread
        // writes; a failed check answers false.
        try {
            listener.send(new ClientboundCustomPayloadPacket(new ErisRawPayload(id, data.clone())));
        } catch (UnsupportedOperationException refused) {
            return false;
        }
        return true;
    }
}
