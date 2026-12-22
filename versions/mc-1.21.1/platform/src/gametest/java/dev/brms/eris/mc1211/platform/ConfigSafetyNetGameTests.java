// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static dev.brms.eris.mc1211.platform.ConfigTestConnections.describe;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.embedded;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.offThread;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.require;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.requireEquals;

import dev.brms.eris.mc1211.platform.ConfigTestConnections.Embedded;
import dev.brms.eris.mc1211.platform.ConfigTestConnections.Wired;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The safety nets of the configuration send queue (ADR-018 E.2): each test fails when the line it
 * protects is removed. Tests that block the server thread have a batch of their own.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigSafetyNetGameTests {

    private ConfigSafetyNetGameTests() {}

    private static DisconnectionDetails reason(String text) {
        return new DisconnectionDetails(Component.literal(text));
    }

    /**
     * The disconnect packet is swallowed, as by a pipeline listener that reschedules it and drops
     * the send listener that would close: only the unconditional close of the stalled-server bypass
     * is left.
     */
    @GameTest(template = "empty", batch = "eris_config_net_swallow", timeoutTicks = 600)
    public static void aSwallowedDisconnectPacketStillCloses(GameTestHelper helper) {
        TestArming.arm();
        Wired wired = new Wired(helper);
        try {
            wired.connection
                    .channel()
                    .pipeline()
                    .addFirst(
                            new ChannelOutboundHandlerAdapter() {
                                @Override
                                public void write(
                                        ChannelHandlerContext context,
                                        Object message,
                                        ChannelPromise promise)
                                        throws Exception {
                                    if (!(message instanceof ClientboundDisconnectPacket)) {
                                        super.write(context, message, promise);
                                    }
                                }
                            });
            long start = System.nanoTime();
            offThread(helper, () -> wired.listener.disconnect(Component.literal("swallowed")));
            // The server thread is this one: it takes no task while it waits here.
            require(helper, Wired.await(wired.closed, 9), "not closed within 9 s");
            long millis = (System.nanoTime() - start) / 1_000_000;
            require(helper, millis >= 5_000, "closed after only " + millis + " ms");
            require(helper, wired.received.isEmpty(), "received " + wired.received);
            // The close records its reason on the event loop: let that task end.
            CountDownLatch recorded = new CountDownLatch(1);
            wired.connection.channel().eventLoop().execute(recorded::countDown);
            require(helper, Wired.await(recorded, 1), "the event loop is blocked");
            DisconnectionDetails details = wired.connection.getDisconnectionDetails();
            require(
                    helper,
                    details != null && details.reason().getString().equals("swallowed"),
                    "reason " + details);
        } finally {
            wired.close();
            TestArming.disarm();
        }
        helper.succeed();
    }

    /** A kick whose {@code original} throws (a failing injection) still closes the connection. */
    @GameTest(template = "empty", batch = "eris_config_net_throw")
    public static void aKickThatThrowsStillCloses(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = embedded(helper);
        ConfigSendQueue queue =
                new ConfigSendQueue(
                        setup.connection(), helper.getLevel().getServer(), () -> {});
        offThread(
                helper,
                () ->
                        queue.disconnect(
                                reason("boom"),
                                args -> {
                                    throw new IllegalStateException("a failing mod injection");
                                }));
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        require(helper, !setup.connection().isConnected(), "the channel is open");
                        setup.connection().handleDisconnection();
                        DisconnectionDetails details = setup.connection().getDisconnectionDetails();
                        require(
                                helper,
                                details != null && details.reason().getString().equals("boom"),
                                "reason " + details);
                        helper.succeed();
                    } finally {
                        TestArming.disarm();
                    }
                });
    }

    /**
     * The drain task queued just before the server stopped never runs: the stall check then drains
     * on the event loop, so {@code original} runs, instead of bypassing it.
     */
    @GameTest(template = "empty", batch = "eris_config_net_stop", timeoutTicks = 400)
    public static void aTaskLostAtServerStopIsDrainedByTheCheck(GameTestHelper helper) {
        Wired wired = new Wired(helper);
        List<String> warnings = new CopyOnWriteArrayList<>();
        var appender = ConfigDisconnectGameTests.capture("did not disconnect", warnings);
        try {
            AtomicBoolean stopped = new AtomicBoolean();
            ConfigSendQueue queue =
                    new ConfigSendQueue(
                            wired.connection,
                            new ConfigSendQueue.ServerThreads() {
                                @Override
                                public boolean isSameThread() {
                                    return false;
                                }

                                @Override
                                public boolean isStopped() {
                                    return stopped.get();
                                }

                                @Override
                                public void execute(Runnable task) {
                                    // lost, as a task queued just before the stop can be
                                }

                                @Override
                                public void later(Runnable task) {}
                            },
                            () -> {});
            AtomicInteger calls = new AtomicInteger();
            AtomicBoolean onLoop = new AtomicBoolean();
            queue.send(new ClientboundPingPacket(1), null, true);
            queue.disconnect(
                    reason("stop"),
                    args -> {
                        calls.incrementAndGet();
                        onLoop.set(wired.connection.channel().eventLoop().inEventLoop());
                        wired.connection.disconnect(reason("stop"));
                        return null;
                    });
            stopped.set(true);
            require(helper, Wired.await(wired.closed, 9), "not closed within 9 s");
            require(helper, calls.get() == 1, "original ran " + calls + " times");
            require(helper, onLoop.get(), "original did not run on the event loop");
            require(helper, warnings.isEmpty(), "bypassed " + warnings);
        } finally {
            ConfigDisconnectGameTests.release(appender);
            wired.close();
        }
        helper.succeed();
    }

    /** A client that leaves while its kick waits on a stalled server is not reported. */
    @GameTest(template = "empty", batch = "eris_config_net_left", timeoutTicks = 400)
    public static void aClientThatLeftWhileAKickWaitedIsNotWarnedAbout(GameTestHelper helper) {
        TestArming.arm();
        Wired wired = new Wired(helper);
        List<String> warnings = new CopyOnWriteArrayList<>();
        var appender = ConfigDisconnectGameTests.capture("did not disconnect", warnings);
        AtomicInteger calls = new AtomicInteger();
        try {
            offThread(helper, () -> wired.listener.send(new ClientboundPingPacket(1)));
            offThread(
                    helper,
                    () ->
                            wired.queue()
                                    .disconnect(
                                            reason("late"),
                                            args -> {
                                                calls.incrementAndGet();
                                                return null;
                                            }));
            wired.connection.channel().close().syncUninterruptibly();
            // Past the check, with the server thread (this one) still busy.
            Thread.sleep(6_500);
            require(helper, warnings.isEmpty(), "warned " + warnings);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            ConfigDisconnectGameTests.release(appender);
        }
        helper.runAfterDelay(
                10,
                () -> {
                    try {
                        require(helper, calls.get() == 1, "original ran " + calls + " times");
                        helper.succeed();
                    } finally {
                        wired.close();
                        TestArming.disarm();
                    }
                });
    }

    /**
     * Several threads send while the server thread sends too, then a kick from the network and one
     * from the server thread: each thread's order holds, nothing is lost, and the first kick closes
     * after every send.
     */
    @GameTest(template = "empty", batch = "eris_config_net_race", timeoutTicks = 600)
    public static void sendsOfSeveralThreadsKeepTheirOrderBeforeTwoKicks(GameTestHelper helper) {
        TestArming.arm();
        try {
            for (int round = 0; round < 20; round++) {
                race(helper, round);
            }
        } finally {
            TestArming.disarm();
        }
        helper.succeed();
    }

    private static void race(GameTestHelper helper, int round) {
        int threads = 3;
        int each = 300;
        try (Wired wired = new Wired(helper)) {
            // What the server side wrote; the peer may drop unread messages at the close.
            List<String> wire = Collections.synchronizedList(new ArrayList<>());
            wired.connection
                    .channel()
                    .pipeline()
                    .addFirst(
                            new ChannelOutboundHandlerAdapter() {
                                @Override
                                public void write(
                                        ChannelHandlerContext context,
                                        Object message,
                                        ChannelPromise promise)
                                        throws Exception {
                                    promise.addListener(
                                            done -> {
                                                if (done.isSuccess()) {
                                                    wire.add(describe(message));
                                                }
                                            });
                                    super.write(context, message, promise);
                                }
                            });
            Thread[] senders = new Thread[threads];
            for (int k = 0; k < threads; k++) {
                int base = (k + 1) * 10_000;
                senders[k] = new Thread(() -> sendPings(wired, base, each));
                senders[k].start();
            }
            sendPings(wired, 0, each); // the server thread
            for (Thread sender : senders) {
                try {
                    sender.join(10_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            offThread(helper, () -> wired.listener.disconnect(Component.literal("first")));
            wired.listener.disconnect(Component.literal("second"));
            require(helper, Wired.await(wired.closed, 3), "round " + round + ": not closed");
            int total = (threads + 1) * each;
            int[] next = new int[threads + 1];
            List<String> written = new ArrayList<>(wire);
            require(
                    helper,
                    written.size() == total + 1,
                    "round " + round + ": " + written.size() + " writes, expected " + (total + 1));
            for (int i = 0; i < total; i++) {
                require(
                        helper,
                        written.get(i).startsWith("ping "),
                        "round " + round + ": " + written.get(i) + " at " + i);
                int id = Integer.parseInt(written.get(i).substring(5));
                require(
                        helper,
                        id % 10_000 == next[id / 10_000]++,
                        "round " + round + ": out of order " + written.get(i));
            }
            requireEquals(
                    helper,
                    written.subList(total, total + 1),
                    List.of("disconnect first"),
                    "round " + round + ": the end of the wire");
        }
    }

    private static void sendPings(Wired wired, int base, int count) {
        for (int i = 0; i < count; i++) {
            wired.listener.send(new ClientboundPingPacket(base + i));
        }
    }
}
