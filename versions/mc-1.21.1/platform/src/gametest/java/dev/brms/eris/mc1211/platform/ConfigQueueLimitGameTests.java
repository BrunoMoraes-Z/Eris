// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static dev.brms.eris.mc1211.platform.ConfigTestConnections.embedded;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.offThread;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.require;

import dev.brms.eris.mc1211.platform.ConfigTestConnections.Embedded;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;

/** ADR-018 Amendment E.4 and E.8 test 6: the protocol of each entry and the limits of the queue. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigQueueLimitGameTests {

    private static final String BATCH = "eris_config_limits";

    private ConfigQueueLimitGameTests() {}

    private static void encoder(Embedded setup, ProtocolInfo<?> protocol) {
        if (setup.channel().pipeline().get("outbound_config") != null) {
            setup.channel().pipeline().remove("outbound_config");
        }
        if (setup.channel().pipeline().get("encoder") != null) {
            setup.channel().pipeline().remove("encoder");
        }
        setup.channel().pipeline().addFirst("encoder", new PacketEncoder<>(protocol));
    }

    private static void unconfigured(Embedded setup) {
        if (setup.channel().pipeline().get("encoder") != null) {
            setup.channel().pipeline().remove("encoder");
        }
        setup.channel().pipeline().addFirst("outbound_config", new ChannelOutboundHandlerAdapter());
    }

    private static ProtocolInfo<?> game(GameTestHelper helper) {
        return GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(
                        helper.getLevel().getServer().registryAccess(), ConnectionType.NEOFORGE));
    }

    private static MinecraftRegisterPayload register() {
        return new MinecraftRegisterPayload(
                Set.of(ResourceLocation.fromNamespaceAndPath("eris", "game")));
    }

    /**
     * E.4 item 2, the {@code onConfigurationFinished} case: a configuration packet is still queued
     * when the protocol is already GAME. It is dropped, and the GAME payload that the server thread
     * sends through the same listener arrives.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void gamePayloadsArriveBehindAQueuedConfigurationPacket(GameTestHelper helper) {
        TestArming.arm();
        try {
            Embedded setup = embedded(helper);
            encoder(setup, ConfigurationProtocols.CLIENTBOUND);
            offThread(helper, () -> setup.listener().send(new ClientboundPingPacket(1)));
            encoder(setup, game(helper));
            setup.listener().send(register());
            List<String> written = setup.written();
            require(helper, written.size() == 1, "exactly the GAME payload: " + written);
            require(helper, setup.connection().isConnected(), "kicked");
        } finally {
            TestArming.disarm();
        }
        helper.succeed();
    }

    /** E.4 item 2: a packet queued in GAME is sent in GAME. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPacketQueuedInGameIsSentInGame(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = embedded(helper);
        encoder(setup, game(helper));
        offThread(helper, () -> setup.listener().send(register()));
        require(helper, setup.written().isEmpty(), "sent directly");
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        require(helper, setup.written().size() == 1, "not sent");
                        helper.succeed();
                    } finally {
                        TestArming.disarm();
                    }
                });
    }

    /** E.4 item 2: the unconfigured placeholder never matches, and writing to it would kick. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anUnconfiguredEncoderNeverMatches(GameTestHelper helper) {
        TestArming.arm();
        Embedded queuedUnconfigured = embedded(helper);
        unconfigured(queuedUnconfigured);
        Embedded drainedUnconfigured = embedded(helper);
        encoder(drainedUnconfigured, ConfigurationProtocols.CLIENTBOUND);
        Embedded stillUnconfigured = embedded(helper);
        unconfigured(stillUnconfigured);
        for (Embedded setup : List.of(queuedUnconfigured, drainedUnconfigured, stillUnconfigured)) {
            offThread(helper, () -> setup.listener().send(new ClientboundPingPacket(1)));
        }
        encoder(queuedUnconfigured, ConfigurationProtocols.CLIENTBOUND);
        unconfigured(drainedUnconfigured);
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        for (Embedded setup :
                                List.of(
                                        queuedUnconfigured,
                                        drainedUnconfigured,
                                        stillUnconfigured)) {
                            require(helper, setup.written().isEmpty(), "a packet was written");
                            require(helper, setup.connection().isConnected(), "kicked");
                        }
                        helper.succeed();
                    } finally {
                        TestArming.disarm();
                    }
                });
    }

    /** A server whose task queue the test runs by hand. */
    private static final class ManualServer implements ConfigSendQueue.ServerThreads {
        final List<Runnable> tasks = new ArrayList<>();

        @Override
        public boolean isSameThread() {
            return false;
        }

        @Override
        public boolean isStopped() {
            return false;
        }

        @Override
        public void execute(Runnable task) {
            tasks.add(task);
        }

        @Override
        public void later(Runnable task) {
            tasks.add(task);
        }
    }

    /** E.4 item 3: a scheduled drain sends 256 entries and then yields. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aScheduledDrainYieldsAfterItsBudget(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        ManualServer server = new ManualServer();
        ConfigSendQueue queue = new ConfigSendQueue(setup.connection(), server, () -> {});
        for (int i = 0; i < 300; i++) {
            queue.send(new ClientboundPingPacket(i), null, true);
        }
        require(helper, server.tasks.size() == 1, "tasks " + server.tasks.size());
        server.tasks.remove(0).run();
        int first = setup.written().size();
        require(helper, first == ConfigSendQueue.DRAIN_BUDGET, "first drain sent " + first);
        require(helper, server.tasks.size() == 1, "not rescheduled");
        server.tasks.remove(0).run();
        int second = setup.written().size();
        require(helper, second == 300 - ConfigSendQueue.DRAIN_BUDGET, "second sent " + second);
        require(helper, server.tasks.isEmpty(), "rescheduled with nothing to do");
        helper.succeed();
    }

    /** E.4 item 4: at the limit the connection is closed and nothing more is accepted. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theQueueLimitClosesTheConnection(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        ManualServer server = new ManualServer();
        ConfigSendQueue queue = new ConfigSendQueue(setup.connection(), server, () -> {});
        for (int i = 0; i < ConfigSendQueue.QUEUE_LIMIT; i++) {
            queue.send(new ClientboundPingPacket(i), null, true);
        }
        require(helper, setup.connection().isConnected(), "closed below the limit");
        require(
                helper,
                !queue.send(new ClientboundPingPacket(-1), null, true),
                "told to send directly");
        require(helper, !setup.connection().isConnected(), "not closed at the limit");
        require(
                helper,
                setup.connection().getDisconnectionDetails() != null,
                "closed without a reason");
        queue.send(new ClientboundPingPacket(-2), null, true);
        server.tasks.remove(0).run();
        require(helper, setup.written().isEmpty(), "written after the close");
        helper.succeed();
    }
}
