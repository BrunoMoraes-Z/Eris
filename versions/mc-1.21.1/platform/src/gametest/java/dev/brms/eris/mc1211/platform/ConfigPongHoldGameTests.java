// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ConfigurationOrderPort;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-018 Amendment D, D.5-1 and D.5-2: the hold of the configuration pong ({@code
 * ConfigPongHoldMixin}, {@link ConfigPongHold}). A real {@code
 * ServerConfigurationPacketListenerImpl} over an embedded channel; "the original ran" is read from
 * what the handler wrote (with id 0 NeoForge answers with its own configuration packets).
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigPongHoldGameTests {

    private ConfigPongHoldGameTests() {}

    private record Setup(
            ServerConfigurationPacketListenerImpl listener,
            Connection connection,
            EmbeddedChannel channel) {}

    private static Setup configuration(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        ServerConfigurationPacketListenerImpl listener =
                new ServerConfigurationPacketListenerImpl(
                        helper.getLevel().getServer(), connection, cookie);
        connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, listener);
        written(channel); // the protocol-change task the setup wrote
        return new Setup(listener, connection, channel);
    }

    private static List<Packet<?>> written(EmbeddedChannel channel) {
        List<Packet<?>> out = new ArrayList<>();
        Object next;
        while ((next = channel.readOutbound()) != null) {
            if (next instanceof Packet<?> packet) {
                out.add(packet);
            }
        }
        return out;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** Runs {@code body} with the guard flag on and the given port published, then restores. */
    private static void armed(ConfigurationOrderPort port, Runnable body) {
        boolean before = NegotiationGuardState.grantedPluginEnabled();
        ConfigurationOrderPort previous = ConfigPongHold.published();
        ConfigPongHold.publish(port);
        NegotiationGuardState.set(true);
        try {
            body.run();
        } finally {
            ConfigPongHold.publish(previous);
            NegotiationGuardState.set(before);
        }
    }

    /** D.5-1: with no plugins the handler runs inline, as in NeoForge. */
    @GameTest(template = "empty", batch = "eris_config_pong_unarmed")
    public static void withoutAGrantThePongRunsInline(GameTestHelper helper) {
        boolean before = NegotiationGuardState.grantedPluginEnabled();
        NegotiationGuardState.set(false);
        try {
            Setup setup = configuration(helper);
            setup.listener().handlePong(new ServerboundPongPacket(0));
            require(
                    helper,
                    !written(setup.channel()).isEmpty(),
                    "the handler did not run inline without a grant");
        } finally {
            NegotiationGuardState.set(before);
        }
        helper.succeed();
    }

    /**
     * D.5-1 and D.5-2: armed, the pong is held and only the task releases it, from another thread
     * (the MixinExtras {@code Operation} is called later and elsewhere); the handler then runs on
     * the event loop.
     */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void anArmedPongIsHeldAndReleasedLaterFromAnotherThread(GameTestHelper helper)
            throws InterruptedException {
        Setup setup = configuration(helper);
        List<Runnable> queued = new ArrayList<>();
        armed(
                queued::add,
                () -> {
                    setup.listener().handlePong(new ServerboundPongPacket(0));
                    require(helper, queued.size() == 1, "the pong was not handed to the port");
                    require(
                            helper,
                            written(setup.channel()).isEmpty(),
                            "the handler ran before the port released it");
                });
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread other =
                new Thread(
                        () -> {
                            try {
                                queued.get(0).run();
                                setup.channel().runPendingTasks();
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        },
                        "eris-test-other");
        // The released handler sends from the other thread: unarmed here, so that the sends are
        // written at once and not queued for this thread.
        boolean before = NegotiationGuardState.grantedPluginEnabled();
        NegotiationGuardState.set(false);
        try {
            other.start();
            other.join(10_000);
        } finally {
            NegotiationGuardState.set(before);
        }
        require(helper, failure.get() == null, "the release failed: " + failure.get());
        require(
                helper,
                !written(setup.channel()).isEmpty(),
                "the original handler did not run after the release");
        helper.succeed();
    }

    /** D.5-2: only id 0 is held. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aPongThatIsNotZeroIsNotHeld(GameTestHelper helper) {
        Setup setup = configuration(helper);
        int[] calls = {0};
        armed(task -> calls[0]++, () -> setup.listener().handlePong(new ServerboundPongPacket(7)));
        require(helper, calls[0] == 0, "a pong with another id was held");
        helper.succeed();
    }

    /** D.5-2 / D.3 rule 7: a port that refuses runs the handler inline. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aRefusingPortRunsTheHandlerInline(GameTestHelper helper) {
        Setup setup = configuration(helper);
        armed(
                task -> {
                    throw new RejectedExecutionException("closed");
                },
                () -> setup.listener().handlePong(new ServerboundPongPacket(0)));
        require(
                helper,
                !written(setup.channel()).isEmpty(),
                "the handler did not run inline after a refusal");
        helper.succeed();
    }

    /** An {@code original} that records that it ran, and on which thread. */
    private static final class Recorded
            implements com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Boolean> onEventLoop = new AtomicReference<>();
        private final Connection connection;
        private final RuntimeException thrown;

        Recorded(Connection connection, RuntimeException thrown) {
            this.connection = connection;
            this.thrown = thrown;
        }

        @Override
        public Void call(Object... args) {
            calls.incrementAndGet();
            onEventLoop.set(connection.channel().eventLoop().inEventLoop());
            if (thrown != null) {
                throw thrown;
            }
            return null;
        }
    }

    /** Holds a pong of {@code setup} and returns the task that releases it. */
    private static Runnable held(GameTestHelper helper, Setup setup, Recorded original) {
        List<Runnable> queued = new ArrayList<>();
        armed(
                queued::add,
                () ->
                        ConfigPongHold.hold(
                                setup.listener(), new ServerboundPongPacket(0), original));
        require(helper, queued.size() == 1 && original.calls.get() == 0, "the pong was not held");
        return queued.get(0);
    }

    /** D.5-2 / D.3 rule 6: a connection that closed before the release drops the pong. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aClosedConnectionDropsTheHeldPong(GameTestHelper helper) {
        Setup setup = configuration(helper);
        Recorded original = new Recorded(setup.connection(), null);
        Runnable release = held(helper, setup, original);
        setup.channel().close();
        release.run();
        setup.channel().runPendingTasks();
        require(helper, original.calls.get() == 0, "the handler ran on a closed connection");
        helper.succeed();
    }

    /** D.3 rule 6: the connection moved on to another listener before the release. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void anotherPacketListenerDropsTheHeldPong(GameTestHelper helper) {
        Setup setup = configuration(helper);
        Recorded original = new Recorded(setup.connection(), null);
        Runnable release = held(helper, setup, original);
        setup.connection()
                .setupInboundProtocol(
                        ConfigurationProtocols.SERVERBOUND,
                        ConfigTestConnections.listener(helper, setup.connection()));
        release.run();
        setup.channel().runPendingTasks();
        require(helper, original.calls.get() == 0, "the handler of a replaced listener ran");
        helper.succeed();
    }

    /** D.3 rule 4: the released handler runs on the connection's event loop, not on the server. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void theReleasedHandlerRunsOnTheEventLoop(GameTestHelper helper) {
        ConfigTestConnections.Wired wired = new ConfigTestConnections.Wired(helper);
        try {
            wired.connection.setupInboundProtocol(
                    ConfigurationProtocols.SERVERBOUND, wired.listener);
            Recorded original = new Recorded(wired.connection, null);
            List<Runnable> queued = new ArrayList<>();
            java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
            armed(
                    queued::add,
                    () -> {
                        wired.connection
                                .channel()
                                .eventLoop()
                                .execute(() -> {
                                    ConfigPongHold.hold(
                                            wired.listener, new ServerboundPongPacket(0), original);
                                    held.countDown();
                                });
                        require(
                                helper,
                                ConfigTestConnections.Wired.await(held, 5),
                                "the event loop did not run");
                    });
            require(helper, queued.size() == 1 && original.calls.get() == 0, "not held");
            queued.get(0).run(); // the server thread
            wired.connection.channel().eventLoop().submit(() -> {}).syncUninterruptibly();
            require(helper, original.calls.get() == 1, "calls " + original.calls);
            require(helper, original.onEventLoop.get(), "the handler left the event loop");
        } finally {
            wired.close();
        }
        helper.succeed();
    }

    /**
     * A handler that hands itself to the server thread is run there again through the same method:
     * a call off the event loop is not held, or it would be held for ever.
     */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aCallOffTheEventLoopIsNotHeld(GameTestHelper helper) {
        ConfigTestConnections.Wired wired = new ConfigTestConnections.Wired(helper);
        try {
            Recorded original = new Recorded(wired.connection, null);
            List<Runnable> queued = new ArrayList<>();
            armed(
                    queued::add,
                    () ->
                            ConfigPongHold.hold(
                                    wired.listener, new ServerboundPongPacket(0), original));
            require(helper, queued.isEmpty(), "held again on the server thread");
            require(helper, original.calls.get() == 1, "the handler did not run");
        } finally {
            wired.close();
        }
        helper.succeed();
    }

    /** What {@code Connection#channelRead0} does: swallowed, and the connection stays open. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aReleasedHandlerThatMovesThreadsKeepsTheConnection(GameTestHelper helper) {
        Setup setup =
                releasedThrowing(
                        helper,
                        net.minecraft.server.RunningOnDifferentThreadException
                                .RUNNING_ON_DIFFERENT_THREAD);
        require(helper, setup.connection().isConnected(), "the connection was closed");
        require(helper, written(setup.channel()).isEmpty(), "something was sent");
        helper.succeed();
    }

    /** As vanilla: {@code server_shutdown}. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aReleasedHandlerThatIsRejectedDisconnects(GameTestHelper helper) {
        requireDisconnected(
                helper,
                releasedThrowing(helper, new RejectedExecutionException("test")),
                "multiplayer.disconnect.server_shutdown");
    }

    /** As vanilla: {@code invalid_packet}. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aReleasedHandlerWithAClassCastDisconnects(GameTestHelper helper) {
        requireDisconnected(
                helper,
                releasedThrowing(helper, new ClassCastException("expected by the test")),
                "multiplayer.disconnect.invalid_packet");
    }

    /** Anything else reaches {@code exceptionCaught}, which tells the client and closes. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aReleasedHandlerThatFailsEndsAsInThePipeline(GameTestHelper helper) {
        Setup setup = releasedThrowing(helper, new IllegalStateException("expected by the test"));
        // With no outbound protocol set up, vanilla sends the login form of the packet.
        require(
                helper,
                written(setup.channel()).stream()
                        .anyMatch(p -> p.getClass().getSimpleName().endsWith("DisconnectPacket")),
                "no disconnect was sent");
        require(helper, !setup.connection().isConnected(), "still connected");
        helper.succeed();
    }

    private static Setup releasedThrowing(GameTestHelper helper, RuntimeException thrown) {
        Setup setup = configuration(helper);
        Recorded original = new Recorded(setup.connection(), thrown);
        held(helper, setup, original).run();
        setup.channel().runPendingTasks();
        require(helper, original.calls.get() == 1, "the handler did not run");
        return setup;
    }

    private static void requireDisconnected(GameTestHelper helper, Setup setup, String key) {
        require(helper, !setup.connection().isConnected(), "still connected");
        var details = setup.connection().getDisconnectionDetails();
        require(
                helper,
                details != null
                        && details.reason().getContents()
                                instanceof
                                net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals(key),
                "reason " + details);
        helper.succeed();
    }

    /** E.6: a kick waits in the send queue: the released pong is dropped. */
    @GameTest(template = "empty", batch = "eris_config_pong")
    public static void aHeldPongIsDroppedWhileADisconnectWaits(GameTestHelper helper) {
        Setup setup = configuration(helper);
        List<Runnable> queued = new ArrayList<>();
        armed(queued::add, () -> setup.listener().handlePong(new ServerboundPongPacket(0)));
        TestArming.arm();
        try {
            ConfigTestConnections.offThread(
                    helper,
                    () ->
                            setup.listener()
                                    .disconnect(net.minecraft.network.chat.Component.empty()));
        } finally {
            TestArming.disarm();
        }
        require(helper, setup.connection().isConnected(), "closed already");
        queued.get(0).run();
        setup.channel().runPendingTasks();
        require(helper, written(setup.channel()).isEmpty(), "the handler ran on a kicked one");
        helper.succeed();
    }

    /** ARCHITECTURE 8.3: the Mixin applied. */
    @GameTest(template = "empty", batch = "eris_config_pong_unarmed")
    public static void configPongHoldMixinIsApplied(GameTestHelper helper)
            throws ClassNotFoundException {
        // The target loads with the first configuration listener: force it.
        Class.forName("net.minecraft.server.network.ServerConfigurationPacketListenerImpl");
        require(
                helper,
                MixinAudit.isApplied("ConfigPongHoldMixin"),
                "ConfigPongHoldMixin was not applied");
        helper.succeed();
    }
}
