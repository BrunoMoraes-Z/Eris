// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.PluginMessageIn;
import dev.brms.eris.bridge.PluginMessagingBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.messaging.ErisRawPayload;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * In-game tests of ADR-037 amendment B (table B.7): a mod wins a channel however it registers, a
 * foreign payload is never written as 0 bytes, the channel tracking is bounded and emits from one
 * place, and the brand is observed. The "other mod" that answers {@code getCodec} is the pair of
 * {@code OrderProbePayloadCodec*Mixin}.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PluginMessagingAmendmentGameTests {

    private static final String BRAND = "minecraft:brand";

    private PluginMessagingAmendmentGameTests() {}

    /** A payload of a mod that never registered it with NeoForge. */
    private record Foreign(Type<Foreign> type, int value) implements CustomPacketPayload {
        static Foreign of(String channel, int value) {
            return new Foreign(new Type<>(ResourceLocation.parse(channel)), value);
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static PluginMessagingBridge messaging() {
        return PluginService.bridge().pluginMessaging();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static CommonListenerCookie cookie() {
        UUID id = UUID.randomUUID();
        return CommonListenerCookie.createInitial(
                new GameProfile(id, "eris-b-" + id.toString().substring(0, 8)), false);
    }

    private static Connection connection() {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        return connection;
    }

    private static ServerPlayer player(GameTestHelper helper, CommonListenerCookie cookie) {
        return new ServerPlayer(
                server(helper),
                helper.getLevel(),
                cookie.gameProfile(),
                cookie.clientInformation());
    }

    private static ServerPlayer place(
            GameTestHelper helper, Connection connection, ServerPlayer player) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(player.getGameProfile(), false);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static ServerPlayer join(GameTestHelper helper) {
        return place(helper, connection(), player(helper, cookie()));
    }

    private static void quit(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static Set<ResourceLocation> ids(String... channels) {
        Set<ResourceLocation> ids = new HashSet<>();
        for (String channel : channels) {
            ids.add(ResourceLocation.parse(channel));
        }
        return ids;
    }

    private static Set<ResourceLocation> numbered(String namespace, int count) {
        Set<ResourceLocation> ids = new HashSet<>();
        for (int i = 0; i < count; i++) {
            ids.add(ResourceLocation.fromNamespaceAndPath(namespace, "c" + i));
        }
        return ids;
    }

    @SuppressWarnings("deprecation") // the plain decorator is what a test needs
    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return RegistryFriendlyByteBuf.decorator(server(helper).registryAccess())
                .apply(Unpooled.buffer());
    }

    /** The payload bytes (after the id) the real clientbound codec writes. */
    private static byte[] encode(GameTestHelper helper, CustomPacketPayload payload) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(
                buf, new ClientboundCustomPayloadPacket(payload));
        buf.readResourceLocation();
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }

    private static CustomPacketPayload serverbound(String channel, byte[] data) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeResourceLocation(ResourceLocation.parse(channel));
        buf.writeBytes(data);
        return ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buf).payload();
    }

    private static CustomPacketPayload clientbound(
            GameTestHelper helper, String channel, byte[] data) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeResourceLocation(ResourceLocation.parse(channel));
        buf.writeBytes(data);
        return ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.decode(buf).payload();
    }

    private static boolean send(ServerPlayer player, String channel) {
        return PluginChannels.send(player, channel, new byte[] {1});
    }

    // --- a mod wins, however it registers (B.1) ------------------------------------------------

    private static StreamCodec<FriendlyByteBuf, CustomPacketPayload> modCodec(String channel) {
        return StreamCodec.of(
                (buf, payload) -> buf.writeInt(((Foreign) payload).value()),
                buf -> Foreign.of(channel, buf.readInt()));
    }

    private static void requireModWins(
            GameTestHelper helper, ServerPlayer player, String channel, String when) {
        byte[] nine = {0, 0, 0, 9};
        require(helper, serverbound(channel, nine) instanceof Foreign, "serverbound " + when);
        require(helper, clientbound(helper, channel, nine) instanceof Foreign, "s2c " + when);
        require(
                helper,
                Arrays.equals(encode(helper, Foreign.of(channel, 9)), nine),
                "the mod payload was not written by its codec " + when);
        require(helper, !send(player, channel), "a plugin sent on a mod channel " + when);
        require(helper, messaging().isReserved(channel), "not reported as owned " + when);
    }

    @GameTest(template = "empty")
    public static void aModThatAnswersTheLookupAlwaysWins(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try {
            for (String priority : List.of("high", "low")) {
                String after = "eris_probe:" + priority + "_after";
                String before = "eris_probe:" + priority + "_before";
                NetworkRegistry.onMinecraftRegister(
                        player.connection.getConnection(), ids(after, before));

                require(helper, !messaging().isReserved(after), "free before the mod " + priority);
                messaging().updateIncomingChannels(Set.of(after));
                require(
                        helper,
                        serverbound(after, new byte[] {1}) instanceof ErisRawPayload,
                        "not served while free " + priority);
                require(helper, send(player, after), "not sent while free " + priority);
                OrderProbe.PAYLOAD_CODECS.put(ResourceLocation.parse(after), modCodec(after));
                requireModWins(helper, player, after, "supplied after the claim, " + priority);

                OrderProbe.PAYLOAD_CODECS.put(ResourceLocation.parse(before), modCodec(before));
                require(helper, messaging().isReserved(before), "owned before the claim");
                messaging().updateIncomingChannels(Set.of(before));
                require(helper, PluginChannels.announced().isEmpty(), "announced a mod channel");
                requireModWins(helper, player, before, "supplied before the claim, " + priority);
            }
        } finally {
            OrderProbe.PAYLOAD_CODECS.clear();
            messaging().updateIncomingChannels(Set.of());
            quit(helper, player);
        }
        helper.succeed();
    }

    private static String failure(GameTestHelper helper, CustomPacketPayload payload) {
        try {
            byte[] written = encode(helper, payload);
            return "wrote " + written.length + " bytes";
        } catch (RuntimeException thrown) {
            return thrown.getClass().getName() + ": " + thrown.getCause().getClass().getName();
        }
    }

    @GameTest(template = "empty")
    public static void aForeignPayloadWithoutACodecFailsAsOnNeoForge(GameTestHelper helper) {
        String channel = "eris_test:foreign";
        messaging().updateIncomingChannels(Set.of(channel));
        try {
            require(helper, PluginChannels.claimed(ResourceLocation.parse(channel)), "not claimed");
            String claimed = failure(helper, Foreign.of(channel, 1));
            PlatformHooks.MESSAGING.setActive(false);
            String off;
            try {
                off = failure(helper, Foreign.of(channel, 1));
            } finally {
                PlatformHooks.MESSAGING.setActive(true);
            }
            require(helper, !off.startsWith("wrote"), "NeoForge wrote it: " + off);
            require(helper, claimed.equals(off), "claimed: " + claimed + ", off: " + off);
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    // --- the WARN --------------------------------------------------------------------------

    private static int noRegistrationWarns(Runnable lookups) {
        List<String> seen = new CopyOnWriteArrayList<>();
        var logger =
                (org.apache.logging.log4j.core.Logger) LogManager.getLogger(NetworkRegistry.class);
        AbstractAppender appender =
                new AbstractAppender("eris-test", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        String message = event.getMessage().getFormattedMessage();
                        if (event.getLevel() == Level.WARN
                                && message.startsWith("No registration for payload")) {
                            seen.add(message);
                        }
                    }
                };
        appender.start();
        logger.addAppender(appender);
        try {
            lookups.run();
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
        return seen.size();
    }

    @GameTest(template = "empty")
    public static void theLookupWarnIsSkippedOnlyForClaimedIds(GameTestHelper helper) {
        String claimed = "eris_test:warned_claimed";
        String free = "eris_test:warned_free";
        messaging().updateIncomingChannels(Set.of(claimed));
        try {
            require(
                    helper,
                    noRegistrationWarns(() -> serverbound(claimed, new byte[] {1})) == 0,
                    "a WARN for a claimed id");
            require(
                    helper,
                    noRegistrationWarns(() -> serverbound(free, new byte[] {1})) == 1,
                    "no WARN for an unclaimed id");
            PlatformHooks.MESSAGING.setActive(false);
            int off;
            try {
                off = noRegistrationWarns(() -> serverbound(claimed, new byte[] {1}));
            } finally {
                PlatformHooks.MESSAGING.setActive(true);
            }
            require(helper, off == 1, "no WARN with messaging off");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    // --- release and limits ------------------------------------------------------------------

    /** B.3: a message sent from {@code onDisable} is encoded after the bridge released. */
    @GameTest(template = "empty")
    public static void aPluginMessageIsWrittenAfterRelease(GameTestHelper helper) {
        String channel = "eris_test:late";
        messaging().updateIncomingChannels(Set.of(channel));
        CustomPacketPayload payload = serverbound(channel, new byte[] {4, 5, 6});
        PluginChannels.Sink sink = (PluginChannels.Sink) messaging();
        PluginChannels.release(sink);
        try {
            require(helper, !PlatformHooks.MESSAGING.active(), "still on");
            require(
                    helper,
                    Arrays.equals(encode(helper, payload), new byte[] {4, 5, 6}),
                    "the bytes changed");
        } finally {
            require(helper, PluginChannels.install(sink), "not reinstalled");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theDecodeLimitFollowsTheFlow(GameTestHelper helper) {
        String channel = "eris_test:big";
        messaging().updateIncomingChannels(Set.of(channel));
        try {
            byte[] data = new byte[40_000];
            data[39_999] = 7;
            require(
                    helper,
                    clientbound(helper, channel, data) instanceof ErisRawPayload s2c
                            && Arrays.equals(s2c.data(), data),
                    "the clientbound bytes were not kept");
            require(
                    helper,
                    serverbound(channel, data) instanceof ErisRawPayload c2s && c2s.data() == null,
                    "a serverbound message over the limit was kept");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    // --- one emitter (B.4) -----------------------------------------------------------------

    private static Subscription changesOf(ServerPlayer player, List<String> seen) {
        return messaging()
                .channelChange()
                .subscribe(change -> {
                    if (change.player().uuid().equals(player.getUUID())) {
                        seen.add((change.registered() ? "+" : "-") + change.channel());
                    }
                });
    }

    @GameTest(template = "empty")
    public static void aRegistrationDuringTheJoinFiresOnce(GameTestHelper helper) {
        List<String> seen = new CopyOnWriteArrayList<>();
        ServerPlayer player = player(helper, cookie());
        Connection connection = connection();
        Consumer<PlayerEvent.PlayerLoggedInEvent> during =
                event -> {
                    if (event.getEntity() == player) {
                        CompletableFuture.runAsync(() ->
                                        player.connection.handleCustomPayload(
                                                new ServerboundCustomPayloadPacket(
                                                        new MinecraftRegisterPayload(
                                                                ids("eris_test:join")))))
                                .join();
                    }
                };
        // Before Eris's own listener, so the channel arrives during the join.
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, PlayerEvent.PlayerLoggedInEvent.class, during);
        Subscription subscription = changesOf(player, seen);
        try {
            place(helper, connection, player);
        } finally {
            NeoForge.EVENT_BUS.unregister(during);
        }
        helper.runAfterDelay(
                5,
                () -> {
                    subscription.close();
                    quit(helper, player);
                    require(helper, seen.equals(List.of("+eris_test:join")), "events: " + seen);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty")
    public static void aLateSubscriberGetsNoBacklog(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> seen = new CopyOnWriteArrayList<>();
        List<Subscription> subscriptions = new ArrayList<>();
        NetworkRegistry.onMinecraftRegister(
                player.connection.getConnection(), ids("eris_test:early"));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    subscriptions.add(changesOf(player, seen));
                    NetworkRegistry.onMinecraftRegister(
                            player.connection.getConnection(), ids("eris_test:later"));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    subscriptions.forEach(Subscription::close);
                    quit(helper, player);
                    require(helper, seen.equals(List.of("+eris_test:later")), "events: " + seen);
                })
                .thenSucceed();
    }

    /**
     * PLAY, CONFIGURATION and PLAY again, as a reconfiguration does. Paper keeps the player object:
     * a channel already reported is not announced again, and one registered or unregistered in
     * between is reported once.
     */
    // Its own batch: the player leaves and joins again over several ticks.
    @GameTest(template = "empty", batch = "messaging_reconfiguration")
    public static void aReconfigurationReportsOnlyWhatChanged(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        Connection connection = player.connection.getConnection();
        List<String> seen = new CopyOnWriteArrayList<>();
        Subscription subscription = changesOf(player, seen);
        ServerPlayer[] current = {player};
        NetworkRegistry.onMinecraftRegister(connection, ids("eris_re:kept"));
        NetworkRegistry.onMinecraftRegister(connection, ids("eris_re:gone"));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    require(helper, seen.size() == 2, "first play: " + seen);
                    seen.clear();
                    // The server asks for the switch and the client acknowledges it.
                    current[0].connection.switchToConfig();
                    current[0].connection.handleConfigurationAcknowledged(
                            ServerboundConfigurationAcknowledgedPacket.INSTANCE);
                    require(
                            helper,
                            connection.getPacketListener()
                                    instanceof ServerConfigurationPacketListenerImpl,
                            "not in the configuration phase");
                    NetworkRegistry.onMinecraftUnregister(connection, ids("eris_re:gone"));
                    NetworkRegistry.onMinecraftRegister(connection, ids("eris_re:new"));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    require(helper, seen.isEmpty(), "fired during configuration: " + seen);
                    ServerPlayer again =
                            player(
                                    helper,
                                    CommonListenerCookie.createInitial(
                                            player.getGameProfile(), false));
                    current[0] = place(helper, connection, again);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    subscription.close();
                    quit(helper, current[0]);
                    require(
                            helper,
                            seen.stream()
                                    .sorted()
                                    .toList()
                                    .equals(List.of("+eris_re:new", "-eris_re:gone")),
                            "after the second join: " + seen);
                })
                .thenSucceed();
    }

    // --- cost and bounds (B.2) ---------------------------------------------------------------

    /** Bytes allocated by one register plus unregister on a connection holding {@code held} ids. */
    private static long bytesPerPacket(int held) {
        Connection connection = connection();
        NetworkRegistry.onMinecraftRegister(connection, numbered("eris_held", held));
        Set<ResourceLocation> one = ids("eris_test:flip");
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 6; round++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 5_000; i++) {
                NetworkRegistry.onMinecraftRegister(connection, one);
                NetworkRegistry.onMinecraftUnregister(connection, one);
            }
            best = Math.min(best, (bean.getCurrentThreadAllocatedBytes() - before) / 10_000);
        }
        return best;
    }

    @GameTest(template = "empty")
    public static void theCostOfAPacketDoesNotGrowWithTheHeldChannels(GameTestHelper helper) {
        long few = bytesPerPacket(128);
        long many = bytesPerPacket(2000);
        System.out.println("ERIS-MESSAGING bytes/packet held128=" + few + " held2000=" + many);
        require(helper, many <= few + 64, "128 held: " + few + " B, 2000 held: " + many + " B");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aFloodQueuesOneTaskAndFiresInBoundedRuns(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        Connection connection = player.connection.getConnection();
        List<String> seen = new CopyOnWriteArrayList<>();
        Subscription subscription = changesOf(player, seen);
        int pending = server(helper).getPendingTasksCount();
        for (ResourceLocation id : numbered("eris_flood", 300)) {
            NetworkRegistry.onMinecraftRegister(connection, Set.of(id));
        }
        int queued = server(helper).getPendingTasksCount() - pending;
        require(helper, queued == 1, "queued tasks: " + queued);
        require(helper, seen.isEmpty(), "fired inline");
        PluginChannels.reconcile(connection);
        require(helper, seen.size() == 128, "one run fired " + seen.size());
        helper.succeedWhen(() -> {
            if (seen.size() != 300) {
                helper.fail("delivered " + seen.size() + " of 300");
            }
            require(helper, new HashSet<>(seen).size() == 300, "duplicates");
            subscription.close();
            quit(helper, player);
        });
    }

    /** The run started by the join itself must queue the rest, not run it inline. */
    @GameTest(template = "empty")
    public static void theJoinFiresOneRunAndQueuesTheRest(GameTestHelper helper) {
        ServerPlayer player = player(helper, cookie());
        Connection connection = connection();
        NetworkRegistry.onMinecraftRegister(connection, numbered("eris_config", 300));
        List<String> seen = new CopyOnWriteArrayList<>();
        Subscription subscription = changesOf(player, seen);
        place(helper, connection, player);
        require(helper, seen.size() == 128, "the join fired " + seen.size());
        helper.succeedWhen(() -> {
            if (seen.size() != 300) {
                helper.fail("delivered " + seen.size() + " of 300");
            }
            subscription.close();
            quit(helper, player);
        });
    }

    // --- brand (B.5) -----------------------------------------------------------------------

    private static byte[] brandBytes(String brand) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf(brand);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }

    // Its own batch: the listened channels must stay while the queued delivery waits, and other
    // tests replace them on the shared bridge.
    @GameTest(template = "empty", batch = "messaging_brand")
    public static void theBrandReachesPluginsAtJoinAndInPlay(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(BRAND));
        CommonListenerCookie cookie = cookie();
        ServerPlayer player = player(helper, cookie);
        Connection connection = connection();
        List<PluginMessageIn> received = new CopyOnWriteArrayList<>();
        Subscription subscription =
                messaging()
                        .inbound()
                        .subscribe(message -> {
                            if (message.player().uuid().equals(player.getUUID())) {
                                received.add(message);
                            }
                        });
        var configuration =
                new ServerConfigurationPacketListenerImpl(server(helper), connection, cookie);
        CompletableFuture.runAsync(() ->
                        configuration.handleCustomPayload(
                                new ServerboundCustomPayloadPacket(new BrandPayload("early"))))
                .join();
        require(helper, received.isEmpty(), "delivered before there is a player");
        place(helper, connection, player);
        require(helper, received.size() == 1, "at join: " + received.size());
        require(
                helper,
                received.get(0).channel().equals(BRAND)
                        && Arrays.equals(received.get(0).data(), brandBytes("early")),
                "not the length-prefixed brand");
        require(helper, !send(player, BRAND), "the brand was sent");
        CompletableFuture.runAsync(() ->
                        player.connection.handleCustomPayload(
                                new ServerboundCustomPayloadPacket(new BrandPayload("later"))))
                .join();
        helper.succeedWhen(() -> {
            if (received.size() != 2) {
                helper.fail("in play: " + received.size());
            }
            require(helper, Arrays.equals(received.get(1).data(), brandBytes("later")), "bytes");
            require(helper, connection.isConnected(), "disconnected");
            subscription.close();
            messaging().updateIncomingChannels(Set.of());
            quit(helper, player);
        });
    }
}
