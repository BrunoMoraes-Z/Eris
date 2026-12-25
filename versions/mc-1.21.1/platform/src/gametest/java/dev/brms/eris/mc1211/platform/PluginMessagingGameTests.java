// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PluginChannelChange;
import dev.brms.eris.bridge.PluginMessageIn;
import dev.brms.eris.bridge.PluginMessagingBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.AdvancedAddEntityPayload;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * In-game tests of plugin messaging (ADR-037, P1): the Mixins are applied, the raw codec is served
 * only for a channel NeoForge has no registration for, a message reaches the hook on the server
 * thread without a disconnect, registrations are tracked in both directions, an oversized message
 * is dropped, and an outgoing message is gated and carries its bytes through the real packet codec.
 * The client side is a real {@code handleCustomPayload} over an embedded channel.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PluginMessagingGameTests {

    private static final String CHANNEL = "eris_test:proxy";
    private static final String OTHER = "eris_test:other";
    private static final String MOD_CHANNEL = "neoforge:advanced_add_entity";

    private PluginMessagingGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    private static PluginMessagingBridge messaging() {
        return bridge().pluginMessaging();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /** Removes a joined player, so no later test sees extra viewers. */
    private static void quit(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            server(helper).getPlayerList().remove(player);
        }
    }

    @SuppressWarnings("removal")
    private static List<Object> packets(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        List<Object> all = new ArrayList<>();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            all.add(packet);
        }
        return all;
    }

    private static PlayerBridge wrapper(ServerPlayer player) {
        return bridge().player(player.getUUID()).orElseThrow();
    }

    /** What the real decoder makes of a client's custom payload on {@code channel}. */
    private static ServerboundCustomPayloadPacket decode(String channel, byte[] data) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeResourceLocation(ResourceLocation.parse(channel));
        buf.writeBytes(data);
        return ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buf);
    }

    /** Runs {@code call} on another thread, as the network thread does for NeoForge's handlers. */
    private static void onNetworkThread(Runnable call) {
        CompletableFuture.runAsync(call).join();
    }

    private static void clientRegisters(ServerPlayer player, String... channels) {
        Set<ResourceLocation> ids = new java.util.LinkedHashSet<>();
        for (String channel : channels) {
            ids.add(ResourceLocation.parse(channel));
        }
        onNetworkThread(() ->
                player.connection.handleCustomPayload(
                        new ServerboundCustomPayloadPacket(new MinecraftRegisterPayload(ids))));
    }

    private static void clientUnregisters(ServerPlayer player, String channel) {
        onNetworkThread(() ->
                player.connection.handleCustomPayload(
                        new ServerboundCustomPayloadPacket(
                                new MinecraftUnregisterPayload(
                                        Set.of(ResourceLocation.parse(channel))))));
    }

    // --- mixins and codec ------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void messagingMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "CustomPayloadCodecMixin",
                        "NetworkRegistryMixin",
                        "OrderProbePayloadCodecHighMixin",
                        "OrderProbePayloadCodecLowMixin",
                        "ServerCommonPacketListenerImplPayloadMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static boolean raw(Object payload) {
        return payload instanceof dev.brms.eris.mc1211.platform.messaging.ErisRawPayload;
    }

    /** The switch follows the bridge; a channel is served only once a plugin names it. */
    @GameTest(template = "empty")
    public static void theCodecIsServedOnlyOnceAChannelIsNamed(GameTestHelper helper) {
        require(helper, PlatformHooks.MESSAGING.active(), "off while the bridge is open");
        messaging().updateIncomingChannels(Set.of());
        require(helper, !raw(decode(CHANNEL, new byte[] {1}).payload()), "served with none named");
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        try {
            require(helper, raw(decode(CHANNEL, new byte[] {1}).payload()), "not served");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    /**
     * P1: the raw codec replaces only the discard fallback of a free channel; {@code getCodec}
     * never returns it, and every other channel and phase keeps the game's answer.
     */
    @GameTest(template = "empty")
    public static void theRawCodecIsServedOnlyForFreeChannels(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL, MOD_CHANNEL, "minecraft:brand"));
        try {
            require(
                    helper,
                    NetworkRegistry.getCodec(
                                    ResourceLocation.parse(CHANNEL),
                                    ConnectionProtocol.PLAY,
                                    PacketFlow.SERVERBOUND)
                            == null,
                    "getCodec answers for a plugin channel");
            Object payload = decode(CHANNEL, new byte[] {1, 2, 3}).payload();
            require(
                    helper,
                    payload instanceof dev.brms.eris.mc1211.platform.messaging.ErisRawPayload r
                            && Arrays.equals(r.data(), new byte[] {1, 2, 3}),
                    "the raw codec did not keep the bytes: " + payload);
            FriendlyByteBuf brand = new FriendlyByteBuf(Unpooled.buffer());
            brand.writeResourceLocation(BrandPayload.TYPE.id());
            brand.writeUtf("x");
            require(
                    helper,
                    ServerboundCustomPayloadPacket.STREAM_CODEC.decode(brand).payload()
                            instanceof BrandPayload,
                    "the brand no longer reaches the game");
            FriendlyByteBuf config = new FriendlyByteBuf(Unpooled.buffer());
            config.writeResourceLocation(ResourceLocation.parse(CHANNEL));
            config.writeByte(1);
            require(
                    helper,
                    !raw(
                            ServerboundCustomPayloadPacket.CONFIG_STREAM_CODEC
                                    .decode(config)
                                    .payload()),
                    "the configuration phase was served");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    // --- inbound ---------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void anInboundMessageReachesTheHookOnTheServerThread(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        ServerPlayer player = join(helper);
        List<PluginMessageIn> received = new CopyOnWriteArrayList<>();
        List<Boolean> onServerThread = new CopyOnWriteArrayList<>();
        Subscription subscription =
                messaging()
                        .inbound()
                        .subscribe(event -> {
                            received.add(event);
                            onServerThread.add(server(helper).isSameThread());
                        });
        byte[] data = {9, 8, 7, 6};
        // NeoForge's handler has no thread check: it runs on the network thread, and the
        // delivery must hop to the server thread.
        onNetworkThread(() -> player.connection.handleCustomPayload(decode(CHANNEL, data)));
        helper.succeedWhen(() -> {
            if (received.size() != 1) {
                helper.fail("expected one message, got " + received.size());
            }
            PluginMessageIn event = received.get(0);
            require(helper, event.channel().equals(CHANNEL), "channel " + event.channel());
            require(helper, Arrays.equals(event.data(), data), "data differs");
            require(helper, event.player().uuid().equals(player.getUUID()), "wrong player");
            require(helper, onServerThread.get(0), "not on the server thread");
            require(
                    helper,
                    player.connection.getConnection().isConnected(),
                    "the player was disconnected");
            subscription.close();
            messaging().updateIncomingChannels(Set.of());
            quit(helper, player);
        });
    }

    @GameTest(template = "empty")
    public static void aChannelNobodyListensOnIsNotDelivered(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        ServerPlayer player = join(helper);
        List<PluginMessageIn> received = new CopyOnWriteArrayList<>();
        Subscription subscription = messaging().inbound().subscribe(received::add);
        // NeoForge decodes it into a DiscardedPayload, which its handler ignores.
        ServerboundCustomPayloadPacket packet = decode(OTHER, new byte[] {1});
        require(helper, !raw(packet.payload()), "an unlistened channel was decoded as raw");
        onNetworkThread(() -> player.connection.handleCustomPayload(packet));
        helper.runAfterDelay(
                5,
                () -> {
                    subscription.close();
                    messaging().updateIncomingChannels(Set.of());
                    require(
                            helper,
                            received.stream()
                                    .noneMatch(e -> e.player().uuid().equals(player.getUUID())),
                            "delivered");
                    require(
                            helper,
                            player.connection.getConnection().isConnected(),
                            "the player was disconnected");
                    quit(helper, player);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty")
    public static void anOversizedMessageIsDroppedWithoutADisconnect(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        ServerPlayer player = join(helper);
        List<PluginMessageIn> received = new CopyOnWriteArrayList<>();
        // Only this player's messages: tests of one batch run side by side on the same hook.
        Subscription subscription =
                messaging()
                        .inbound()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(player.getUUID())) {
                                received.add(event);
                            }
                        });
        ServerboundCustomPayloadPacket packet = decode(CHANNEL, new byte[40000]);
        onNetworkThread(() -> player.connection.handleCustomPayload(packet));
        helper.runAfterDelay(
                5,
                () -> {
                    subscription.close();
                    messaging().updateIncomingChannels(Set.of());
                    require(helper, received.isEmpty(), "an oversized message was delivered");
                    require(
                            helper,
                            player.connection.getConnection().isConnected(),
                            "the player was disconnected");
                    quit(helper, player);
                    helper.succeed();
                });
    }

    // --- registrations -----------------------------------------------------------------------

    /**
     * A register and an unregister of one channel before the main thread looked cancel out, which
     * is the recorded difference from Paper (ADR-037 B.2); once it looked, both are reported.
     */
    @GameTest(template = "empty")
    public static void registrationsAreTrackedAndFiredOncePerChannel(GameTestHelper helper) {
        List<String> seen = new CopyOnWriteArrayList<>();
        List<Boolean> onServerThread = new CopyOnWriteArrayList<>();
        ServerPlayer player = join(helper);
        Subscription subscription =
                messaging()
                        .channelChange()
                        .subscribe(change -> {
                            if (change.player().uuid().equals(player.getUUID())) {
                                seen.add((change.registered() ? "+" : "-") + change.channel());
                                onServerThread.add(server(helper).isSameThread());
                            }
                        });
        clientRegisters(player, CHANNEL, OTHER);
        clientRegisters(player, CHANNEL);
        clientUnregisters(player, OTHER);
        require(
                helper,
                wrapper(player).pluginChannels().equals(Set.of(CHANNEL)),
                "not tracked: " + wrapper(player).pluginChannels());
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    require(helper, seen.equals(List.of("+" + CHANNEL)), "changes: " + seen);
                    clientRegisters(player, OTHER);
                })
                .thenIdle(5)
                .thenExecute(() -> clientUnregisters(player, OTHER))
                .thenIdle(5)
                .thenExecute(() -> {
                    subscription.close();
                    require(
                            helper,
                            seen.equals(List.of("+" + CHANNEL, "+" + OTHER, "-" + OTHER)),
                            "changes: " + seen);
                    require(helper, !onServerThread.contains(false), "off the server thread");
                    quit(helper, player);
                })
                .thenSucceed();
    }

    /** A registration made in CONFIGURATION is tracked, and plugins learn of it at join. */
    @GameTest(template = "empty")
    public static void aConfigurationRegistrationIsAnnouncedAtJoin(GameTestHelper helper) {
        List<PluginChannelChange> changes = new CopyOnWriteArrayList<>();
        Subscription subscription = messaging().channelChange().subscribe(changes::add);
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // No game listener yet: this is what the configuration phase looks like.
        NetworkRegistry.onMinecraftRegister(connection, Set.of(ResourceLocation.parse(CHANNEL)));
        require(
                helper,
                PluginChannels.clientChannels(connection).contains(CHANNEL),
                "the configuration registration was not tracked");
        require(helper, changes.isEmpty(), "an event fired without a player");
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        helper.runAfterDelay(
                2,
                () -> {
                    subscription.close();
                    boolean announced =
                            changes.stream()
                                            .filter(c ->
                                                    c.registered()
                                                            && c.channel().equals(CHANNEL)
                                                            && c.player().uuid().equals(id))
                                            .count()
                                    == 1;
                    quit(helper, player);
                    require(helper, announced, "the channel was not announced at join: " + changes);
                    helper.succeed();
                });
    }

    // --- outbound ----------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    @GameTest(template = "empty")
    public static void sendingIsGatedAndKeepsTheBytes(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        PlayerBridge bridged = wrapper(player);
        byte[] data = {5, 4, 3, 2, 1};
        require(helper, !bridged.sendPluginMessage(CHANNEL, data), "sent to an unregistered one");

        clientRegisters(player, CHANNEL, "minecraft:brand", MOD_CHANNEL);
        require(helper, !bridged.sendPluginMessage("minecraft:brand", data), "sent a built-in");
        require(helper, !bridged.sendPluginMessage(MOD_CHANNEL, data), "sent on a mod channel");
        require(
                helper,
                !bridged.sendPluginMessage(CHANNEL, new byte[1048577]),
                "sent more than 1 MiB");
        packets(player);

        // From another thread, as a proxy plugin does; the channel is not in the incoming set.
        boolean sent =
                CompletableFuture.supplyAsync(() -> bridged.sendPluginMessage(CHANNEL, data))
                        .join();
        require(helper, sent, "the registered channel was refused");
        data[0] = 99; // the caller reuses its array: the packet must hold a copy
        List<Object> out = packets(player);
        require(helper, out.size() == 1, "expected one packet, got " + out.size());
        ClientboundCustomPayloadPacket packet = (ClientboundCustomPayloadPacket) out.get(0);
        RegistryFriendlyByteBuf buf =
                RegistryFriendlyByteBuf.decorator(server(helper).registryAccess())
                        .apply(Unpooled.buffer());
        ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(buf, packet);
        require(helper, buf.readResourceLocation().toString().equals(CHANNEL), "channel id");
        byte[] wire = new byte[buf.readableBytes()];
        buf.readBytes(wire);
        require(
                helper,
                Arrays.equals(wire, new byte[] {5, 4, 3, 2, 1}),
                "the wire bytes are " + Arrays.toString(wire));
        quit(helper, player);
        helper.succeed();
    }

    /** A NeoForge channel a plugin names is decoded and written by its own codec. */
    @SuppressWarnings("deprecation") // the plain decorator is what a test needs
    @GameTest(template = "empty")
    public static void aModChannelIsIgnoredByMessaging(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(MOD_CHANNEL));
        try {
            // AdvancedAddEntityPayload: entity id 5, then a byte array holding one 9.
            byte[] data = {5, 1, 9};
            RegistryFriendlyByteBuf buf =
                    RegistryFriendlyByteBuf.decorator(server(helper).registryAccess())
                            .apply(Unpooled.buffer());
            buf.writeResourceLocation(ResourceLocation.parse(MOD_CHANNEL));
            buf.writeBytes(data);
            var packet = ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.decode(buf);
            require(
                    helper,
                    packet.payload() instanceof AdvancedAddEntityPayload entity
                            && entity.entityId() == 5,
                    "not decoded by the mod codec: " + packet.payload());
            ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(buf, packet);
            buf.readResourceLocation();
            byte[] written = new byte[buf.readableBytes()];
            buf.readBytes(written);
            require(helper, Arrays.equals(written, data), "written: " + Arrays.toString(written));
            require(helper, messaging().isReserved(MOD_CHANNEL), "not reported as owned");
            require(helper, PluginChannels.announced().isEmpty(), "announced a mod channel");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    /** D2 core: a payload a mod registered keeps its own codec, whatever a plugin says. */
    @GameTest(template = "empty")
    public static void aRegisteredModPayloadKeepsItsOwnCodec(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(TestModPayloads.CHANNEL));
        try {
            Object decoded = decode(TestModPayloads.CHANNEL, new byte[] {0, 0, 0, 7}).payload();
            require(
                    helper,
                    decoded instanceof TestModPayloads.Ping ping && ping.value() == 7,
                    "the mod codec did not decode its own payload: " + decoded);
            require(helper, messaging().isReserved(TestModPayloads.CHANNEL), "mod not reserved");
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reservedChannelsAreReported(GameTestHelper helper) {
        require(helper, !messaging().isReserved("minecraft:brand"), "the brand can be listened to");
        require(helper, messaging().isReserved("minecraft:register"), "minecraft namespace");
        require(helper, messaging().isReserved("neoforge:anything"), "neoforge namespace");
        require(helper, messaging().isReserved(MOD_CHANNEL), "neoforge payload");
        require(helper, messaging().isReserved("Not A Channel"), "an unparseable id");
        require(helper, !messaging().isReserved(CHANNEL), "a free channel");
        helper.succeed();
    }

    // --- join ----------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aJoiningPlayerIsToldTheIncomingChannels(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        ServerPlayer joiner = join(helper);
        messaging().updateIncomingChannels(Set.of());
        boolean registered = false;
        for (Object packet : packets(joiner)) {
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof MinecraftRegisterPayload register) {
                registered |= register.newChannels().contains(ResourceLocation.parse(CHANNEL));
            }
        }
        require(helper, registered, "no minecraft:register with the channel");

        ServerPlayer quiet = join(helper);
        for (Object packet : packets(quiet)) {
            require(
                    helper,
                    !(packet instanceof ClientboundCustomPayloadPacket custom
                            && custom.payload() instanceof MinecraftRegisterPayload),
                    "a register was sent with no incoming channel");
        }
        quit(helper, joiner, quiet);
        helper.succeed();
    }

    /** The brand payload (vanilla) is untouched by an active messaging hook. */
    @GameTest(template = "empty")
    public static void vanillaPayloadsAreUntouchedWhileActive(GameTestHelper helper) {
        messaging().updateIncomingChannels(Set.of(CHANNEL));
        try {
            ServerPlayer player = join(helper);
            player.connection.handleCustomPayload(
                    new ServerboundCustomPayloadPacket(new BrandPayload("vanilla")));
            require(
                    helper,
                    player.connection.getConnection().isConnected(),
                    "the brand payload disconnected the player");
            quit(helper, player);
        } finally {
            messaging().updateIncomingChannels(Set.of());
        }
        helper.succeed();
    }
}
