// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static dev.brms.eris.mc1211.platform.ConfigTestConnections.embedded;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.offThread;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.require;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.requireEquals;

import dev.brms.eris.mc1211.platform.ConfigTestConnections.Embedded;
import dev.brms.eris.mc1211.platform.ConfigTestConnections.Wired;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/** ADR-018 Amendment E.2 and E.8 tests 2 to 4: a disconnect is an entry of the send queue. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigDisconnectGameTests {

    private static final String BATCH = "eris_config_disconnect";

    private ConfigDisconnectGameTests() {}

    private static Component text(String value) {
        return Component.literal(value);
    }

    /** Runs the assertions some ticks later, disarming whatever they do. */
    private static void later(GameTestHelper helper, Runnable body) {
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        body.run();
                        helper.succeed();
                    } finally {
                        TestArming.disarm();
                    }
                });
    }

    private static void armed(Runnable body) {
        TestArming.arm();
        try {
            body.run();
        } catch (Throwable t) {
            TestArming.disarm();
            throw t;
        }
    }

    /** E.2: from the server thread everything queued goes first, then the kick, at once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aServerThreadDisconnectDrainsTheQueueFirst(GameTestHelper helper) {
        armed(() -> {
            Embedded setup = embedded(helper);
            offThread(
                    helper,
                    () -> {
                        setup.listener().send(new ClientboundPingPacket(1));
                        setup.listener().send(new ClientboundPingPacket(2));
                    });
            setup.listener().disconnect(text("server"));
            requireEquals(
                    helper,
                    setup.written(),
                    List.of("ping 1", "ping 2", "disconnect server"),
                    "the wire");
            require(helper, !setup.connection().isConnected(), "the channel is open");
            later(helper, () -> requireEquals(helper, setup.written(), List.of(), "after"));
        });
    }

    /** E.2: a listener of a queued packet kicks while the drain runs: the kick joins the queue. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDisconnectFromInsideADrainKeepsItsPlace(GameTestHelper helper) {
        armed(() -> {
            Embedded setup = embedded(helper);
            offThread(
                    helper,
                    () -> {
                        setup.listener()
                                .send(
                                        new ClientboundPingPacket(1),
                                        PacketSendListener.thenRun(
                                                () -> setup.listener().disconnect(text("inside"))));
                        setup.listener().send(new ClientboundPingPacket(2));
                    });
            later(
                    helper,
                    () -> {
                        requireEquals(
                                helper,
                                setup.written(),
                                List.of("ping 1", "ping 2", "disconnect inside"),
                                "the wire");
                        require(helper, !setup.connection().isConnected(), "the channel is open");
                    });
        });
    }

    /** E.2: two kicks are two entries; the first one closes and its reason stays. */
    @GameTest(template = "empty", batch = BATCH)
    public static void ofTwoDisconnectsTheFirstReasonWins(GameTestHelper helper) {
        armed(() -> {
            Embedded setup = embedded(helper);
            offThread(
                    helper,
                    () -> {
                        setup.listener().disconnect(text("first"));
                        setup.listener().disconnect(text("second"));
                    });
            requireEquals(helper, setup.written(), List.of(), "before the drain");
            later(
                    helper,
                    () -> {
                        requireEquals(
                                helper, setup.written(), List.of("disconnect first"), "the wire");
                        DisconnectionDetails details = setup.connection().getDisconnectionDetails();
                        require(
                                helper,
                                details != null && details.reason().getString().equals("first"),
                                "reason " + details);
                    });
        });
    }

    /** E.2 item 4: while the kick is queued the listener is closed and starts no task. */
    @GameTest(template = "empty", batch = BATCH)
    public static void whileADisconnectWaitsNothingElseStarts(GameTestHelper helper) {
        armed(() -> {
            Embedded setup = embedded(helper);
            require(helper, setup.listener().isAcceptingMessages(), "not accepting");
            offThread(helper, () -> setup.listener().disconnect(text("kicked")));
            require(helper, setup.connection().isConnected(), "closed too early");
            require(helper, !setup.listener().isAcceptingMessages(), "still accepting");
            // Adds the join task and starts the next task: nothing may start.
            setup.listener().returnToWorld();
            later(
                    helper,
                    () ->
                            requireEquals(
                                    helper,
                                    setup.written(),
                                    List.of("disconnect kicked"),
                                    "a task started after the kick"));
        });
    }

    /** The control of the test above: with no kick queued the same call starts the task. */
    @GameTest(template = "empty", batch = BATCH)
    public static void withoutADisconnectTheTaskStarts(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        setup.listener().returnToWorld();
        requireEquals(
                helper,
                setup.written(),
                List.of("ClientboundFinishConfigurationPacket"),
                "the join task");
        helper.succeed();
    }

    /**
     * E.2 item 4 and E.12: a kick that another injection cancels leaves the connection usable and
     * is logged once.
     */
    @GameTest(template = "empty", batch = "eris_config_disconnect_warn")
    public static void aCancelledDisconnectLeavesTheConnectionUsable(GameTestHelper helper) {
        armed(() -> {
            List<String> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
            Appender appender = capture("was cancelled", warnings);
            Embedded setup = embedded(helper);
            offThread(helper, () -> setup.listener().send(new ClientboundPingPacket(1)));
            AtomicInteger calls = new AtomicInteger();
            // An original that does nothing is what a cancelling injection leaves.
            offThread(
                    helper,
                    () ->
                            setup.queue()
                                    .disconnect(
                                            new DisconnectionDetails(text("no")),
                                            args -> {
                                                calls.incrementAndGet();
                                                return null;
                                            }));
            require(helper, !setup.listener().isAcceptingMessages(), "accepting");
            later(
                    helper,
                    () -> {
                        require(helper, calls.get() == 1, "calls " + calls);
                        require(
                                helper,
                                setup.listener().isAcceptingMessages(),
                                "the listener stayed closed");
                        setup.listener().send(new ClientboundPingPacket(2));
                        requireEquals(
                                helper, setup.written(), List.of("ping 1", "ping 2"), "the wire");
                        release(appender);
                        require(helper, warnings.size() == 1, "warnings " + warnings);
                    });
        });
    }

    /**
     * E.8 test 3, on a real event loop: the drain has run but its writes still wait on the loop,
     * and a kick made on that loop does not close the channel ahead of them.
     */
    @GameTest(template = "empty", batch = "eris_config_disconnect_loop", timeoutTicks = 200)
    public static void aNettyDisconnectDoesNotOvertakeDrainedWrites(GameTestHelper helper) {
        armed(() -> {
            Wired wired = new Wired(helper);
            CountDownLatch queued = new CountDownLatch(1);
            CountDownLatch drained = new CountDownLatch(1);
            CountDownLatch kicked = new CountDownLatch(1);
            wired.connection
                    .channel()
                    .eventLoop()
                    .execute(() -> {
                        wired.listener.send(new ClientboundPingPacket(1));
                        wired.listener.send(new ClientboundPingPacket(2));
                        queued.countDown();
                        // The server thread drains now; its writes land behind
                        // this task.
                        Wired.await(drained, 5);
                        wired.listener.disconnect(text("loop"));
                        kicked.countDown();
                    });
            require(helper, Wired.await(queued, 5), "the sends did not queue");
            // A server-thread send drains the queue inline, ahead of its own write.
            wired.listener.send(new ClientboundPingPacket(3));
            drained.countDown();
            require(helper, Wired.await(kicked, 5), "the disconnect blocked");
            helper.runAfterDelay(
                    10,
                    () -> {
                        try {
                            require(helper, Wired.await(wired.closed, 2), "not closed");
                            requireEquals(
                                    helper,
                                    new ArrayList<>(wired.received),
                                    List.of("ping 1", "ping 2", "ping 3", "disconnect loop"),
                                    "received");
                            helper.succeed();
                        } finally {
                            wired.close();
                            TestArming.disarm();
                        }
                    });
        });
    }

    /**
     * E.8 test 4: the server thread is stalled. The connection's event loop sends what is queued
     * and the reason and closes within 7 s, without blocking; {@code original} runs once
     * afterwards.
     */
    @GameTest(template = "empty", batch = "eris_config_disconnect_stall", timeoutTicks = 400)
    public static void aStalledServerIsBypassed(GameTestHelper helper) {
        armed(() -> {
            Wired wired = new Wired(helper);
            AtomicInteger calls = new AtomicInteger();
            offThread(helper, () -> wired.listener.send(new ClientboundPingPacket(1)));
            offThread(
                    helper,
                    () ->
                            wired.queue()
                                    .disconnect(
                                            new DisconnectionDetails(text("stalled")),
                                            args -> {
                                                calls.incrementAndGet();
                                                return null;
                                            }));
            long start = System.nanoTime();
            // The server thread is this one: it takes no task while it waits here.
            boolean closed = Wired.await(wired.closed, 7);
            long millis = (System.nanoTime() - start) / 1_000_000;
            require(helper, closed, "not closed within 7 s");
            require(helper, millis >= 4_000, "closed after only " + millis + " ms");
            CountDownLatch loopFree = new CountDownLatch(1);
            wired.connection.channel().eventLoop().execute(loopFree::countDown);
            require(helper, Wired.await(loopFree, 1), "the event loop is blocked");
            requireEquals(
                    helper,
                    new ArrayList<>(wired.received),
                    List.of("ping 1", "disconnect stalled"),
                    "received");
            require(helper, calls.get() == 0, "original ran off the server thread");
            helper.runAfterDelay(
                    10,
                    () -> {
                        try {
                            require(helper, calls.get() == 1, "original ran " + calls);
                            helper.succeed();
                        } finally {
                            wired.close();
                            TestArming.disarm();
                        }
                    });
        });
    }

    /** E.2: on a stopped server the caller drains, also what a lost task left behind. */
    @GameTest(template = "empty", batch = BATCH)
    public static void onAStoppedServerTheCallerDrains(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        boolean[] stopped = {false};
        ConfigSendQueue queue =
                new ConfigSendQueue(
                        setup.connection(),
                        new ConfigSendQueue.ServerThreads() {
                            @Override
                            public boolean isSameThread() {
                                return false;
                            }

                            @Override
                            public boolean isStopped() {
                                return stopped[0];
                            }

                            @Override
                            public void execute(Runnable task) {
                                // lost, as a task queued just before the stop can be
                            }

                            @Override
                            public void later(Runnable task) {}
                        },
                        () -> {});
        queue.send(new ClientboundPingPacket(1), null, true);
        requireEquals(helper, setup.written(), List.of(), "before the stop");
        stopped[0] = true;
        Thread[] ran = new Thread[1];
        boolean now =
                queue.disconnect(
                        new DisconnectionDetails(text("stop")),
                        args -> {
                            ran[0] = Thread.currentThread();
                            setup.connection().disconnect(text("stop"));
                            return null;
                        });
        require(helper, !now, "the caller was told to call original again");
        require(helper, ran[0] == Thread.currentThread(), "original did not run on the caller");
        requireEquals(helper, setup.written(), List.of("ping 1"), "the wire");
        require(helper, !setup.connection().isConnected(), "the channel is open");
        helper.succeed();
    }

    private static Appender capture(String part, List<String> into) {
        Appender appender =
                new AbstractAppender(
                        "eris-cancel-capture", (Filter) null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        String message = event.getMessage().getFormattedMessage();
                        if (message.contains(part)) {
                            into.add(message);
                        }
                    }
                };
        appender.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        return appender;
    }

    private static void release(Appender appender) {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().getRootLogger().removeAppender(appender.getName());
        context.updateLoggers();
        appender.stop();
    }

    /** ARCHITECTURE 8.3: the Mixin applied. */
    @GameTest(template = "empty", batch = BATCH)
    public static void configDisconnectPendingMixinIsApplied(GameTestHelper helper) {
        embedded(helper);
        require(
                helper,
                MixinAudit.isApplied("ConfigDisconnectPendingMixin"),
                "ConfigDisconnectPendingMixin was not applied");
        helper.succeed();
    }
}
