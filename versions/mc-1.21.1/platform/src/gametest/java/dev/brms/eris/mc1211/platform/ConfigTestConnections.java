// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.local.LocalAddress;
import io.netty.channel.local.LocalChannel;
import io.netty.channel.local.LocalServerChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * Real configuration listeners for the GameTests of the send queue: over an embedded channel (runs
 * on the calling thread) or over a pair of local channels with real event loops.
 */
public final class ConfigTestConnections {

    private ConfigTestConnections() {}

    public record Embedded(
            ServerConfigurationPacketListenerImpl listener,
            Connection connection,
            EmbeddedChannel channel) {

        /** What was written since the last call, as {@link #describe} names it. */
        List<String> written() {
            List<String> out = new ArrayList<>();
            Object next;
            while ((next = channel.readOutbound()) != null) {
                out.add(describe(next));
            }
            return out;
        }

        ConfigSendQueue queue() {
            return ((ConfigSendQueueHolder) (Object) listener).eris$sendQueue();
        }
    }

    static String describe(Object packet) {
        if (packet instanceof ClientboundPingPacket ping) {
            return "ping " + ping.getId();
        }
        if (packet instanceof ClientboundDisconnectPacket kick) {
            return "disconnect " + kick.reason().getString();
        }
        return packet.getClass().getSimpleName();
    }

    static ServerConfigurationPacketListenerImpl listener(
            GameTestHelper helper, Connection connection) {
        UUID id = UUID.randomUUID();
        return new ServerConfigurationPacketListenerImpl(
                helper.getLevel().getServer(),
                connection,
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false));
    }

    public static Embedded embedded(GameTestHelper helper) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        return new Embedded(listener(helper, connection), connection, channel);
    }

    /** A connection on a real event loop and what its peer received. */
    static final class Wired implements AutoCloseable {
        final ServerConfigurationPacketListenerImpl listener;
        final Connection connection;
        final List<String> received = new CopyOnWriteArrayList<>();
        final CountDownLatch closed = new CountDownLatch(1);
        private final DefaultEventLoopGroup serverLoop = new DefaultEventLoopGroup(1);
        private final DefaultEventLoopGroup clientLoop = new DefaultEventLoopGroup(1);

        Wired(GameTestHelper helper) {
            connection = new Connection(PacketFlow.SERVERBOUND);
            listener = listener(helper, connection);
            LocalAddress address = new LocalAddress("eris-test-" + UUID.randomUUID());
            CountDownLatch accepted = new CountDownLatch(1);
            new ServerBootstrap()
                    .group(serverLoop)
                    .channel(LocalServerChannel.class)
                    .childHandler(
                            new ChannelInitializer<Channel>() {
                                @Override
                                protected void initChannel(Channel channel) {
                                    channel.pipeline().addLast("packet_handler", connection);
                                    channel.pipeline()
                                            .addLast(
                                                    new ChannelInboundHandlerAdapter() {
                                                        @Override
                                                        public void channelActive(
                                                                ChannelHandlerContext context) {
                                                            // Connection calls on to here
                                                            // before it keeps the channel: count
                                                            // down once it returned.
                                                            context.executor()
                                                                    .execute(accepted::countDown);
                                                        }
                                                    });
                                }
                            })
                    .bind(address)
                    .syncUninterruptibly();
            new Bootstrap()
                    .group(clientLoop)
                    .channel(LocalChannel.class)
                    .handler(
                            new ChannelInboundHandlerAdapter() {
                                @Override
                                public void channelRead(
                                        ChannelHandlerContext context, Object message) {
                                    received.add(describe(message));
                                }

                                @Override
                                public void channelInactive(ChannelHandlerContext context) {
                                    closed.countDown();
                                }
                            })
                    .connect(address)
                    .syncUninterruptibly();
            await(accepted, 5);
        }

        ConfigSendQueue queue() {
            return ((ConfigSendQueueHolder) (Object) listener).eris$sendQueue();
        }

        static boolean await(CountDownLatch latch, int seconds) {
            try {
                return latch.await(seconds, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        @Override
        public void close() {
            connection.channel().close();
            serverLoop.shutdownGracefully(0, 1, TimeUnit.SECONDS);
            clientLoop.shutdownGracefully(0, 1, TimeUnit.SECONDS);
        }
    }

    /** Runs {@code body} on a plain thread (the stand-in for the Netty thread) and waits. */
    static void offThread(GameTestHelper helper, Runnable body) {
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
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive() || failure.get() != null) {
            helper.fail("off-thread call failed or blocked: " + failure.get());
        }
    }

    static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    static void requireEquals(
            GameTestHelper helper, List<String> actual, List<String> expected, String what) {
        require(helper, actual.equals(expected), what + ": " + actual + ", expected " + expected);
    }
}
