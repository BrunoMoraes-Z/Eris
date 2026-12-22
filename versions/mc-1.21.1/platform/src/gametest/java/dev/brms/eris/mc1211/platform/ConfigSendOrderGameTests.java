// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketEncoder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-018 Amendment C.2 (gap G3): while a plugin with the NMS grant runs, a send from a non-server
 * thread to a configuration listener is validated on the caller and handed to the server thread in
 * FIFO order. A real {@code ServerConfigurationPacketListenerImpl} over an embedded channel; the
 * Netty thread is a plain thread, and what the connection wrote is read from the channel.
 *
 * <p>Rules covered: 2 (the scope), 3 (eager validation), 4 (FIFO; a server-thread send drains the
 * queue and then sends, E.4), a disconnect packet keeps its place (E.2), a packet queued past the
 * phase is dropped, and unarmed nothing is deferred. The disconnects themselves are in {@link
 * ConfigDisconnectGameTests}.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigSendOrderGameTests {

    private record Setup(ServerConfigurationPacketListenerImpl listener, EmbeddedChannel channel) {}

    private static Setup configuration(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        return new Setup(
                new ServerConfigurationPacketListenerImpl(
                        helper.getLevel().getServer(), connection, cookie),
                channel);
    }

    /** Runs {@code body} on a plain thread (the stand-in for the Netty thread) and waits. */
    private static Throwable offThread(Runnable body) throws InterruptedException {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                body.run();
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        },
                        "eris-test-netty");
        thread.start();
        thread.join(10_000);
        return failure.get();
    }

    private static List<Object> written(EmbeddedChannel channel) {
        List<Object> out = new ArrayList<>();
        Object next;
        while ((next = channel.readOutbound()) != null) {
            out.add(next);
        }
        return out;
    }

    private static List<Integer> pingIds(List<Object> packets) {
        List<Integer> ids = new ArrayList<>();
        for (Object packet : packets) {
            if (packet instanceof ClientboundPingPacket ping) {
                ids.add(ping.getId());
            }
        }
        return ids;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** Rules 2 and 4: sends from both threads reach the wire in call order, nothing overtakes. */
    @GameTest(template = "empty", batch = "eris_config_send")
    public static void sendsKeepCallOrderAcrossThreads(GameTestHelper helper)
            throws InterruptedException {
        TestArming.arm();
        try {
            Setup setup = configuration(helper);
            Throwable failure =
                    offThread(() -> {
                        setup.listener().send(new ClientboundPingPacket(1));
                        setup.listener().send(new ClientboundPingPacket(2));
                    });
            require(helper, failure == null, "off-thread send failed: " + failure);
            // E.4: the server thread drains the queue inline and then sends directly.
            setup.listener().send(new ClientboundPingPacket(3));
            List<Integer> first = pingIds(written(setup.channel()));
            require(helper, first.equals(List.of(1, 2, 3)), "wire order " + first);
            failure = offThread(() -> setup.listener().send(new ClientboundPingPacket(4)));
            require(helper, failure == null, "off-thread send failed: " + failure);
            require(helper, written(setup.channel()).isEmpty(), "an off-thread send went direct");
            helper.runAfterDelay(
                    4,
                    () -> {
                        try {
                            List<Integer> ids = pingIds(written(setup.channel()));
                            require(helper, ids.equals(List.of(4)), "after the drain " + ids);
                            // Drained: the server thread goes straight through again.
                            setup.listener().send(new ClientboundPingPacket(5));
                            require(
                                    helper,
                                    pingIds(written(setup.channel())).equals(List.of(5)),
                                    "a server-thread send with an empty queue was deferred");
                            helper.succeed();
                        } finally {
                            TestArming.disarm();
                        }
                    });
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** Rule 3: NeoForge's own validation throws on the caller thread, and nothing is queued. */
    @GameTest(template = "empty", batch = "eris_config_send")
    public static void validationThrowsOnTheCallerThread(GameTestHelper helper)
            throws InterruptedException {
        TestArming.arm();
        try {
            Setup setup = configuration(helper);
            Thread[] caller = new Thread[1];
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            Throwable failure =
                    offThread(() -> {
                        caller[0] = Thread.currentThread();
                        try {
                            setup.listener()
                                    .send(new ClientboundCustomPayloadPacket(new Unregistered()));
                        } catch (Throwable t) {
                            thrown.set(t);
                        }
                    });
            require(helper, failure == null, "the thread failed: " + failure);
            require(
                    helper,
                    thrown.get() instanceof UnsupportedOperationException,
                    "NeoForge's validation did not throw on the calling thread: " + thrown.get());
            helper.runAfterDelay(
                    3,
                    () -> {
                        try {
                            require(
                                    helper,
                                    written(setup.channel()).isEmpty(),
                                    "the rejected payload was sent anyway");
                            helper.succeed();
                        } finally {
                            TestArming.disarm();
                        }
                    });
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** E.2 item 5: a disconnect packet sent through {@code send} is an ordinary entry. */
    @GameTest(template = "empty", batch = "eris_config_send")
    public static void aDisconnectPacketKeepsItsPlace(GameTestHelper helper)
            throws InterruptedException {
        TestArming.arm();
        try {
            Setup setup = configuration(helper);
            Throwable failure =
                    offThread(() -> {
                        setup.listener().send(new ClientboundPingPacket(1));
                        setup.listener().send(new ClientboundPingPacket(2));
                        setup.listener()
                                .send(new ClientboundDisconnectPacket(Component.literal("kicked")));
                    });
            require(helper, failure == null, "off-thread send failed: " + failure);
            require(helper, written(setup.channel()).isEmpty(), "something went direct");
            helper.runAfterDelay(
                    4,
                    () -> {
                        try {
                            List<Object> all = written(setup.channel());
                            require(
                                    helper,
                                    all.size() == 3
                                            && pingIds(all.subList(0, 2)).equals(List.of(1, 2))
                                            && all.get(2) instanceof ClientboundDisconnectPacket,
                                    "wire " + all);
                            helper.succeed();
                        } finally {
                            TestArming.disarm();
                        }
                    });
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** Rule 7: a send that lands after the phase ended is dropped, not encoded in GAME. */
    @GameTest(template = "empty", batch = "eris_config_send")
    public static void aSendQueuedPastTheConfigurationPhaseIsDropped(GameTestHelper helper)
            throws InterruptedException {
        TestArming.arm();
        try {
            Setup setup = configuration(helper);
            setup.channel()
                    .pipeline()
                    .addFirst("encoder", new PacketEncoder<>(ConfigurationProtocols.CLIENTBOUND));
            Throwable failure =
                    offThread(() -> setup.listener().send(new ClientboundPingPacket(1)));
            // Queued in CONFIGURATION; the phase ends before the drain.
            setup.channel().pipeline().remove("encoder");
            setup.channel()
                    .pipeline()
                    .addFirst("encoder", new PacketEncoder<>(LoginProtocols.CLIENTBOUND));
            require(helper, failure == null, "off-thread send failed: " + failure);
            helper.runAfterDelay(
                    4,
                    () -> {
                        try {
                            require(
                                    helper,
                                    written(setup.channel()).isEmpty(),
                                    "a configuration packet was written after the phase ended");
                            helper.succeed();
                        } finally {
                            TestArming.disarm();
                        }
                    });
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** Rule 7, the control: with a CONFIGURATION encoder the same send is written. */
    @GameTest(template = "empty", batch = "eris_config_send")
    public static void aSendInTheConfigurationPhaseIsWritten(GameTestHelper helper)
            throws InterruptedException {
        TestArming.arm();
        try {
            Setup setup = configuration(helper);
            setup.channel()
                    .pipeline()
                    .addFirst("encoder", new PacketEncoder<>(ConfigurationProtocols.CLIENTBOUND));
            Throwable failure =
                    offThread(() -> setup.listener().send(new ClientboundPingPacket(1)));
            require(helper, failure == null, "off-thread send failed: " + failure);
            helper.runAfterDelay(
                    4,
                    () -> {
                        try {
                            require(
                                    helper,
                                    !written(setup.channel()).isEmpty(),
                                    "the deferred configuration packet was never written");
                            helper.succeed();
                        } finally {
                            TestArming.disarm();
                        }
                    });
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** Rule 1: with no grant an off-thread send is not deferred (the call is the original). */
    @GameTest(template = "empty", batch = "eris_config_send_unarmed")
    public static void withoutAGrantNothingIsDeferred(GameTestHelper helper)
            throws InterruptedException {
        boolean before = NegotiationGuardState.grantedPluginEnabled();
        NegotiationGuardState.set(false);
        try {
            Setup setup = configuration(helper);
            Throwable failure =
                    offThread(() -> setup.listener().send(new ClientboundPingPacket(1)));
            require(helper, failure == null, "off-thread send failed: " + failure);
            List<Object> now = written(setup.channel());
            require(helper, pingIds(now).equals(List.of(1)), "the send was deferred: " + now);
        } finally {
            NegotiationGuardState.set(before);
        }
        helper.succeed();
    }

    /** ARCHITECTURE 8.3: the Mixin applied (its target loads in the game layer). */
    @GameTest(template = "empty", batch = "eris_config_send_unarmed")
    public static void configSendOrderMixinIsApplied(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("ConfigSendOrderMixin"),
                "ConfigSendOrderMixin was not applied");
        helper.succeed();
    }

    /** A payload NeoForge has no channel for. */
    private record Unregistered() implements CustomPacketPayload {
        private static final Type<Unregistered> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("eris", "unregistered"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
